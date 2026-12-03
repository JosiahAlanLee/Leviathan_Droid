#include "transport.hpp"
#include "output.hpp"
#include "snapshot_mailbox.hpp"
#include "callback_timing.hpp"
#include <aaudio/AAudio.h>
#include <jni.h>
#include <atomic>
#include <memory>
#include <ctime>
#include <unistd.h>
namespace {
AAudioStream* stream=nullptr;
// Stream pointer and all producer state still protected by Java class monitor.
// Polling workers use only atomics, never dereference stream.
std::atomic<bool> streamActive{false};
std::unique_ptr<ld::Synth> synth;
ld::UserFrames userFrames{};
bool userLoaded=false;
ld::Weights customWeights{};
bool customLoaded=false;
std::atomic<int> peakLoad{0},deadlineMisses{0};
std::atomic<uint64_t> elapsedNs{0},renderedFrames{0},callbackCount{0};
// Initial callback thread ID for correlating scheduler events in Perfetto.
std::atomic<int> callbackTid{0};
std::array<std::atomic<int>,7> voiceCounts{};
std::atomic<bool> scopeEnabled{false};
ld::CallbackTiming callbackTiming;
constexpr int64_t visualIntervalNs=100000000;
int64_t lastScopePublishNs=0,lastVoicePublishNs=0;
ld::SnapshotMailbox<int,15> modMailbox;
ld::SnapshotMailbox<uint32_t,1> lanMailbox;
std::atomic<uint64_t> lanInput{0}; // monotonic ms << 9 | code: 0 local, 1 absent, 2..257 word
std::array<std::atomic<int>,4> memoryCounts{};
std::array<std::atomic<int>,512> traceData{};
std::atomic<unsigned> traceRevision{0};
unsigned lastTraceVersion=0;
constexpr unsigned cap=1024;
ld::EventRing<cap> notes;
ld::EventRing<256> clocks;
ld::Timeline<cap> pending;
ld::Timeline<256> clockPending;
ld::TransportJournal journal;
std::atomic<unsigned> generation{0};
std::atomic<int> fault{0},tempo{0},transport{0},dropped{0};
std::atomic<bool> overflow{false},clockOverflow{false};
bool recoverClock=false;
uint64_t recoveredSerial=0;
unsigned renderGeneration=0;
uint64_t sequence=0;
int rate=48000;
aaudio_format_t outputFormat=AAUDIO_FORMAT_PCM_FLOAT;
ld::ReferenceTone reference;
// One coherent mixer setting, applied by the audio writer at callback boundaries.
static_assert(std::atomic<uint32_t>::is_always_lock_free,"stereo config must be lock-free");
std::atomic<uint32_t> stereoConfig{ld::centeredStereo};
std::atomic<int> referenceCommand{-1};
std::atomic<bool> referencePlaying{false};
std::array<float,512> pcmScratch{};
int64_t nowNs(){timespec t{};clock_gettime(CLOCK_MONOTONIC,&t);return int64_t(t.tv_sec)*1000000000LL+t.tv_nsec;}
void clearAudio(unsigned g){pending.clear();synth->panic();reference.stop();renderGeneration=g;}
void renderSegment(void* data,int offset,int frames,bool test){
    auto renderFloat=[&](float* out,int count){
        if(test){reference.render(out,count);synth->advanceReferenceClock(count);}
        else synth->render(out,count);
    };
    if(outputFormat==AAUDIO_FORMAT_PCM_FLOAT){renderFloat(static_cast<float*>(data)+2*offset,frames);return;}
    auto* out=static_cast<int16_t*>(data)+2*offset;
    while(frames>0){
        int count=std::min(frames,256);
        renderFloat(pcmScratch.data(),count);
        ld::convertPcm16(pcmScratch.data(),out,2*count);
        out+=2*count;frames-=count;
    }
}
aaudio_data_callback_result_t render(AAudioStream*,void*,void* data,int32_t frames){
    const int64_t start=nowNs();
    synth->setStereo(stereoConfig.load(std::memory_order_relaxed));
    // One TID lookup per stream, no trace writes or allocations in the callback.
    if(callbackTid.load(std::memory_order_relaxed)==0)
        callbackTid.store(gettid(),std::memory_order_relaxed);
    // Note generation only. Transport events have their own ring and heap,
    // so a panic cannot discard a queued Start/Stop/Continue/SPP or pulse.
    unsigned noteLimit=notes.snapshotHead(),clockLimit=clocks.snapshotHead();
    unsigned g=generation.load(std::memory_order_acquire);
    if(g!=renderGeneration)clearAudio(g);
    bool discard=overflow.exchange(false,std::memory_order_acq_rel);
    if(discard)clearAudio(g);
    ld::TimedEvent e;
    while(notes.popUntil(noteLimit,e)){
        if(!discard&&e.generation==g&&!pending.push(e)){
            dropped.fetch_add(1);clearAudio(g);discard=true;
        }
    }
    if(clockOverflow.exchange(false,std::memory_order_acq_rel))recoverClock=true;
    while(clocks.popUntil(clockLimit,e)){
        if(e.seq<=recoveredSerial)continue;
        if(!clockPending.push(e)){recoverClock=true;dropped.fetch_add(1);}
    }
    if(recoverClock){
        ld::ClockSnapshot snapshot;uint64_t serial=0;
        if(journal.trySnapshot(snapshot,serial)){
            // Overload is exceptional: silence notes and recover the most
            // recently received transport state. Do not replay its ticks.
            clearAudio(g);clockPending.clear();synth->restoreClock(snapshot,start);
            recoveredSerial=serial;recoverClock=false;
        }
    }
    int cmd=referenceCommand.exchange(-1,std::memory_order_acq_rel);
    if(cmd>=0){synth->panic();reference.start(cmd,rate);}
    bool test=reference.active();
    const auto lan=lanInput.load(std::memory_order_acquire);
    const unsigned code=unsigned(lan&511);
    // The LAN worker can publish during this callback. Read the local
    // clock after loading its atomic packet, not the earlier block start.
    const uint64_t ms=code>=2&&code<=257?uint64_t(nowNs()/1000000):0;
    const bool fresh=ms>=(lan>>9)&&ms-(lan>>9)<750;
    synth->setLanWord(code==0?-1:(code>=2&&code<=257&&fresh?int(code-2):-2));
    synth->setScopeCollection(scopeEnabled.load(std::memory_order_relaxed));
    int cursor=0;
    while(!pending.empty()||!clockPending.empty()){
        bool useClock=pending.empty()||(!clockPending.empty()&&ld::earlier(clockPending.top(),pending.top()));
        auto &next=useClock?clockPending.top():pending.top();
        int at=ld::frameOffset(next.ns,start,rate,frames);
        if(at>=frames)break;
        if(at>cursor){renderSegment(data,cursor,at-cursor,test);cursor=at;}
        auto event=useClock?clockPending.pop():pending.pop();
        if(!test||(event.event.status&0xf0)!=0x90||event.event.status>=0xf0)
            synth->timedEvent(event.event,event.ns);
        if(event.event.status==0xff||event.event.status==0xfc)reference.stop();
    }
    if(cursor<frames)renderSegment(data,cursor,frames-cursor,test);
    referencePlaying.store(reference.active(),std::memory_order_relaxed);
    if(test&&!reference.active())synth->panic();
    if(!test&&scopeEnabled.load(std::memory_order_relaxed)&&
       start-lastScopePublishNs>=visualIntervalNs&&synth->traceVersion()!=lastTraceVersion){
        lastScopePublishNs=start;
        traceRevision.fetch_add(1);
        for(int c=0;c<4;c++)for(int i=0;i<128;i++)traceData[c*128+i].store(int(synth->trace(c,i)*32767));
        traceRevision.fetch_add(1);lastTraceVersion=synth->traceVersion();
    }
    const auto lanTicket=lanMailbox.ticket();
    if(lanMailbox.enabled(lanTicket)&&!test){
        uint32_t word=0;for(int i=0;i<4;i++)word|=uint32_t(synth->byteWord(i))<<(8*i);
        lanMailbox.publish(lanTicket,{word},nowNs());
    }else lanMailbox.clearPublished();
    const auto modTicket=modMailbox.ticket();
    if(modMailbox.enabled(modTicket)&&!test){
        const auto bus=synth->modBus();
        std::array<int,15> values{};
        for(int i=0;i<15;i++)values[i]=int(ld::safeBipolar(bus[i])*32767);
        modMailbox.publish(modTicket,values,nowNs());
    }else modMailbox.clearPublished();
    for(int c=0;c<4;c++)memoryCounts[c].store(int(synth->memoryCount(c)),std::memory_order_relaxed);
    tempo.store(synth->bpmMilli(),std::memory_order_relaxed);
    transport.store(synth->clockRunning()?1:0,std::memory_order_relaxed);
    // Diagnostics do not need a voice scan at audio-buffer frequency.
    if(start-lastVoicePublishNs>=visualIntervalNs){
        lastVoicePublishNs=start;
        const auto counts=synth->activeEngineCounts();
        for(int i=0;i<7;i++)voiceCounts[i].store(counts[i],std::memory_order_relaxed);
    }
    if(frames>0){
        const auto elapsed=uint64_t(std::max<int64_t>(0,nowNs()-start));
        elapsedNs.fetch_add(elapsed,std::memory_order_relaxed);
        renderedFrames.fetch_add(uint64_t(frames),std::memory_order_relaxed);
        callbackCount.fetch_add(1,std::memory_order_relaxed);
        const double rawLoad=double(elapsed)*rate/(double(frames)*1.e6);
        callbackTiming.record(elapsed,rawLoad);
        const int load=int(std::min(1000000.,rawLoad));
        if(load>peakLoad.load(std::memory_order_relaxed))peakLoad.store(load,std::memory_order_relaxed);
        if(rawLoad>1000.)deadlineMisses.fetch_add(1,std::memory_order_relaxed);
    }
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}
void error(AAudioStream*,void*,aaudio_result_t e){fault.store(e);}
void stop(){
    streamActive.store(false);
    if(stream){AAudioStream_requestStop(stream);AAudioStream_close(stream);stream=nullptr;}
    callbackTid.store(0,std::memory_order_relaxed);
    lastScopePublishNs=lastVoicePublishNs=0;
    // Callback is stopped; invalidate tickets before any subsequent start.
    modMailbox.invalidate();lanMailbox.invalidate();
    synth.reset();reference.stop();referenceCommand.store(-1);referencePlaying.store(false);traceRevision.fetch_add(1);for(auto &x:traceData)x.store(0);traceRevision.fetch_add(1);lastTraceVersion=0;for(auto &c:memoryCounts)c.store(0);for(auto &c:voiceCounts)c.store(0);pending.clear();clockPending.clear();notes.reset();clocks.reset();overflow.store(false);clockOverflow.store(false);recoverClock=false;recoveredSerial=0;
    renderGeneration=generation.load();tempo.store(0);transport.store(0);
}
}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_start(JNIEnv*,jclass,jint device,jint mode,jint bursts,jint format,jint requestedRate){
    stop();fault.store(0);dropped.store(0);peakLoad.store(0);deadlineMisses.store(0);elapsedNs.store(0);renderedFrames.store(0);callbackCount.store(0);callbackTiming.reset();
    AAudioStreamBuilder* b=nullptr;
    auto rc=AAudio_createStreamBuilder(&b);if(rc!=AAUDIO_OK)return rc;
    AAudioStreamBuilder_setDirection(b,AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setChannelCount(b,2);
    const auto wanted=format==1?AAUDIO_FORMAT_PCM_I16:AAUDIO_FORMAT_PCM_FLOAT;
    AAudioStreamBuilder_setFormat(b,wanted);
    if(requestedRate==44100||requestedRate==48000)AAudioStreamBuilder_setSampleRate(b,requestedRate);
    AAudioStreamBuilder_setPerformanceMode(b,mode==2?AAUDIO_PERFORMANCE_MODE_NONE:AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    if(mode==2)AAudioStreamBuilder_setBufferCapacityInFrames(b,8192);
    AAudioStreamBuilder_setSharingMode(b,AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setUsage(b,AAUDIO_USAGE_MEDIA);
    AAudioStreamBuilder_setContentType(b,AAUDIO_CONTENT_TYPE_MUSIC);
    if(device!=0)AAudioStreamBuilder_setDeviceId(b,device);
    AAudioStreamBuilder_setDataCallback(b,render,nullptr);
    AAudioStreamBuilder_setErrorCallback(b,error,nullptr);
    rc=AAudioStreamBuilder_openStream(b,&stream);AAudioStreamBuilder_delete(b);
    if(rc!=AAUDIO_OK){stream=nullptr;return rc;}
    outputFormat=AAudioStream_getFormat(stream);
    if(outputFormat!=wanted||AAudioStream_getChannelCount(stream)!=2){
        stop();return AAUDIO_ERROR_INVALID_FORMAT;
    }
    if(device!=0&&AAudioStream_getDeviceId(stream)!=device){stop();return AAUDIO_ERROR_UNAVAILABLE;}
    rate=AAudioStream_getSampleRate(stream);synth=std::make_unique<ld::Synth>(rate,userLoaded?&userFrames:nullptr,customLoaded?&customWeights:nullptr);
    synth->restoreClock(journal.producerSnapshot(),nowNs());
    const int burst=AAudioStream_getFramesPerBurst(stream),capacity=AAudioStream_getBufferCapacityInFrames(stream);
    if(burst>0&&capacity>0)AAudioStream_setBufferSizeInFrames(stream,std::min(capacity,burst*std::clamp(int(bursts),2,16)));
    rc=AAudioStream_requestStart(stream);if(rc!=AAUDIO_OK){stop();return rc;}
    streamActive.store(true);
    return rate;
}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_stop(JNIEnv*,jclass){stop();}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_flush(JNIEnv*,jclass){referenceCommand.store(0,std::memory_order_release);generation.fetch_add(1,std::memory_order_acq_rel);}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_resetTransport(JNIEnv*,jclass){
    // Service teardown only, after stream close and MIDI disconnection.
    if(!stream)journal.reset(++sequence);
}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_send(JNIEnv*,jclass,jint s,jint a,jint b,jlong timestamp){
    const int64_t now=nowNs();
    const int64_t when=timestamp<=0?now:std::min<int64_t>(timestamp,now+250000000LL);
    if(ld::isTransport(s)){
        uint64_t seq=++sequence;
        // Keep receiving clock while audio is stopped/recovering.
        journal.record(s,a,b,when,seq);
        if(stream&&!clocks.push({{s,a,b},when,seq,0})){
            dropped.fetch_add(1);clockOverflow.store(true,std::memory_order_release);
        }
        return;
    }
    if(!stream)return;
    if(!notes.push({{s,a,b},when,++sequence,generation.load(std::memory_order_acquire)})){
        dropped.fetch_add(1);overflow.store(true,std::memory_order_release);
    }
}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_setStereo(JNIEnv*,jclass,jint a,jint b,jint c,jint d,jboolean mono){
    stereoConfig.store(ld::packStereo(a,b,c,d,mono!=0),std::memory_order_relaxed);
}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_callbackTid(JNIEnv*,jclass){return callbackTid.load(std::memory_order_relaxed);}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_fault(JNIEnv*,jclass){return fault.load();}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_xruns(JNIEnv*,jclass){return stream?AAudioStream_getXRunCount(stream):-1;}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_device(JNIEnv*,jclass){return stream?AAudioStream_getDeviceId(stream):0;}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_bpm(JNIEnv*,jclass){return tempo.load();}
extern "C" JNIEXPORT jboolean JNICALL Java_org_leviathan_droid_NativeAudio_running(JNIEnv*,jclass){return transport.load()!=0;}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_dropped(JNIEnv*,jclass){return dropped.load();}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_bufferMicros(JNIEnv*,jclass){
    if(!stream)return -1;
    int64_t frame=0,stamp=0;
    if(AAudioStream_getTimestamp(stream,CLOCK_MONOTONIC,&frame,&stamp)!=AAUDIO_OK)return -1;
    const double played=frame+double(nowNs()-stamp)*rate/1.e9;
    const double queued=AAudioStream_getFramesWritten(stream)-played;
    return int(std::max(0.,std::min(1.e6,queued*1.e6/rate)));
}

extern "C" JNIEXPORT jboolean JNICALL Java_org_leviathan_droid_NativeAudio_setUserFrames(JNIEnv* env,jclass,jshortArray frames){
    if(stream)return JNI_FALSE;
    if(!frames){userLoaded=false;return JNI_TRUE;}
    if(env->GetArrayLength(frames)!=int(userFrames.size()))return JNI_FALSE;
    env->GetShortArrayRegion(frames,0,int(userFrames.size()),reinterpret_cast<jshort*>(userFrames.data()));
    if(env->ExceptionCheck())return JNI_FALSE;
    userLoaded=true;return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL Java_org_leviathan_droid_NativeAudio_setModel(JNIEnv* env,jclass,jfloatArray model){
    if(stream)return JNI_FALSE;
    if(!model){customLoaded=false;return JNI_TRUE;}
    if(env->GetArrayLength(model)!=ld::neuralWeights)return JNI_FALSE;
    ld::Weights candidate{};
    env->GetFloatArrayRegion(model,0,ld::neuralWeights,candidate.data());
    if(env->ExceptionCheck()||!ld::validWeights(candidate))return JNI_FALSE;
    customWeights=candidate;customLoaded=true;return JNI_TRUE;
}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_peakLoad(JNIEnv*,jclass){return peakLoad.load();}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_deadlineMisses(JNIEnv*,jclass){return deadlineMisses.load();}

extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_memoryFrames(JNIEnv*,jclass,jint part){return part>=0&&part<4?memoryCounts[part].load():0;}

extern "C" JNIEXPORT jfloatArray JNICALL Java_org_leviathan_droid_NativeAudio_scope(JNIEnv* env,jclass){
    std::array<jfloat,512> values{};
    unsigned before=traceRevision.load();if(before&1)return nullptr;
    for(int i=0;i<512;i++)values[i]=traceData[i].load()/32767.f;
    if(traceRevision.load()!=before)return nullptr;
    jfloatArray result=env->NewFloatArray(512);
    if(result)env->SetFloatArrayRegion(result,0,512,values.data());
    return result;
}

extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_bufferFrames(JNIEnv*,jclass){return stream?AAudioStream_getBufferSizeInFrames(stream):0;}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_burstFrames(JNIEnv*,jclass){return stream?AAudioStream_getFramesPerBurst(stream):0;}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_capacityFrames(JNIEnv*,jclass){return stream?AAudioStream_getBufferCapacityInFrames(stream):0;}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_performanceMode(JNIEnv*,jclass){return stream?AAudioStream_getPerformanceMode(stream):0;}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_resizeBuffer(JNIEnv*,jclass,jint frames){
    if(!stream)return -1;
    int capacity=AAudioStream_getBufferCapacityInFrames(stream);
    if(capacity<=0||frames<=0)return -1;
    return AAudioStream_setBufferSizeInFrames(stream,std::min(int(frames),capacity));
}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_meanLoad(JNIEnv*,jclass){
    uint64_t n=renderedFrames.load(std::memory_order_relaxed);
    return n?int(std::min(1000000.,double(elapsedNs.load(std::memory_order_relaxed))*rate/(double(n)*1.e6))):0;
}
extern "C" JNIEXPORT jlong JNICALL Java_org_leviathan_droid_NativeAudio_callbackCount(JNIEnv*,jclass){return jlong(callbackCount.load(std::memory_order_relaxed));}
extern "C" JNIEXPORT jlongArray JNICALL Java_org_leviathan_droid_NativeAudio_callbackTiming(JNIEnv* env,jclass){
    const auto summary=callbackTiming.summary();
    std::array<jlong,6> out{};
    std::copy(summary.begin(),summary.end(),out.begin());
    jlongArray result=env->NewLongArray(out.size());
    if(result)env->SetLongArrayRegion(result,0,out.size(),out.data());
    return result;
}
extern "C" JNIEXPORT jintArray JNICALL Java_org_leviathan_droid_NativeAudio_engineVoices(JNIEnv* env,jclass){
    std::array<jint,7> counts{};
    for(int i=0;i<7;i++)counts[i]=voiceCounts[i].load(std::memory_order_relaxed);
    jintArray result=env->NewIntArray(7);
    if(result)env->SetIntArrayRegion(result,0,7,counts.data());
    return result;
}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_setScopeEnabled(JNIEnv*,jclass,jboolean on){scopeEnabled.store(on!=0,std::memory_order_relaxed);}

extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_format(JNIEnv*,jclass){
    return stream?(outputFormat==AAUDIO_FORMAT_PCM_I16?1:outputFormat==AAUDIO_FORMAT_PCM_FLOAT?2:0):0;
}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_reference(JNIEnv*,jclass,jint mode){
    if(stream&&mode>=0&&mode<=3)referenceCommand.store(mode,std::memory_order_release);
}
extern "C" JNIEXPORT jboolean JNICALL Java_org_leviathan_droid_NativeAudio_referencePlaying(JNIEnv*,jclass){return referencePlaying.load()?JNI_TRUE:JNI_FALSE;}

extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_setModBusEnabled(JNIEnv*,jclass,jboolean enabled){
    modMailbox.setEnabled(enabled!=0);
}
extern "C" JNIEXPORT jboolean JNICALL Java_org_leviathan_droid_NativeAudio_modBus(JNIEnv* env,jclass,jfloatArray out){
    if(!out||env->GetArrayLength(out)!=15||!streamActive.load()||fault.load()!=0)return JNI_FALSE;
    const auto ticket=modMailbox.ticket();
    std::array<int,15> raw{};
    if(!modMailbox.read(raw,nowNs(),250000000LL)||ticket!=modMailbox.ticket()||!streamActive.load()||fault.load()!=0)return JNI_FALSE;
    std::array<jfloat,15> values{};
    for(int i=0;i<15;i++)values[i]=raw[i]/32767.f;
    env->SetFloatArrayRegion(out,0,15,values.data());return env->ExceptionCheck()?JNI_FALSE:JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_setLanEnabled(JNIEnv*,jclass,jboolean enabled){
    lanMailbox.setEnabled(enabled!=0);
}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_setLanInput(JNIEnv*,jclass,jint word){
    unsigned code=word==-1?0:word>=0&&word<=255?unsigned(word+2):1;
    lanInput.store((uint64_t(nowNs()/1000000)<<9)|code,std::memory_order_release);
}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_lanWord(JNIEnv*,jclass,jint reg){
    if(reg<0||reg>3||!streamActive.load()||fault.load()!=0)return -1;
    const auto ticket=lanMailbox.ticket();
    std::array<uint32_t,1> word{};
    if(!lanMailbox.read(word,nowNs(),250000000LL)||ticket!=lanMailbox.ticket()||!streamActive.load()||fault.load()!=0)return -1;
    return jint((word[0]>>(8*reg))&255);
}
