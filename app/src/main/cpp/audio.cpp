#include "timeline.hpp"
#include <aaudio/AAudio.h>
#include <jni.h>
#include <atomic>
#include <memory>
#include <ctime>
namespace {
AAudioStream* stream=nullptr;
std::unique_ptr<ld::Synth> synth;
ld::UserFrames userFrames{};
bool userLoaded=false;
ld::Weights customWeights{};
bool customLoaded=false;
std::atomic<int> peakLoad{0},deadlineMisses{0};
std::array<std::atomic<int>,4> memoryCounts{};
constexpr unsigned cap=1024;
std::array<ld::TimedEvent,cap> queue{};
ld::Timeline<cap> pending;
std::atomic<unsigned> head{0},tail{0},generation{0};
std::atomic<int> fault{0},tempo{0},transport{0},dropped{0};
std::atomic<bool> overflow{false};
unsigned renderGeneration=0;
uint64_t sequence=0;
int rate=48000;
int64_t nowNs(){timespec t{};clock_gettime(CLOCK_MONOTONIC,&t);return int64_t(t.tv_sec)*1000000000LL+t.tv_nsec;}
void clearAudio(unsigned g){pending.clear();synth->panic();synth->resetClock();renderGeneration=g;}
aaudio_data_callback_result_t render(AAudioStream*,void*,void* data,int32_t frames){
    const int64_t start=nowNs();
    // Snapshot the producer head before generation. A flush concurrent with
    // this callback must not cause post-flush events in a newer generation
    // to be consumed under an older generation snapshot.
    unsigned t=tail.load(std::memory_order_relaxed);
    const unsigned h=head.load(std::memory_order_acquire);
    const unsigned g=generation.load(std::memory_order_acquire);
    if(g!=renderGeneration)clearAudio(g);
    if(overflow.exchange(false,std::memory_order_acq_rel)){
        clearAudio(g);tail.store(h,std::memory_order_release);t=h;
    }
    bool full=false;
    // Fixed ring, fixed heap, no dynamic allocation on the audio thread.
    for(;t!=h;t=(t+1)%cap){
        const auto e=queue[t];
        if(e.generation==g&&!pending.push(e)){full=true;break;}
    }
    if(full){dropped.fetch_add(1);clearAudio(g);t=h;}
    tail.store(t,std::memory_order_release);
    auto* out=static_cast<float*>(data);
    int cursor=0;
    while(!pending.empty()){
        int at=ld::frameOffset(pending.top().ns,start,rate,frames);
        if(at>=frames)break;
        if(at>cursor){synth->render(out+cursor*2,at-cursor);cursor=at;}
        auto e=pending.pop();synth->timedEvent(e.event,e.ns);
    }
    if(cursor<frames)synth->render(out+cursor*2,frames-cursor);
    for(int c=0;c<4;c++)memoryCounts[c].store(int(synth->memoryCount(c)),std::memory_order_relaxed);
    tempo.store(synth->bpmMilli(),std::memory_order_relaxed);
    transport.store(synth->clockRunning()?1:0,std::memory_order_relaxed);
    if(frames>0){
        const int load=int(std::min(1000000.,double(nowNs()-start)*rate/(double(frames)*1.e6)));
        if(load>peakLoad.load(std::memory_order_relaxed))peakLoad.store(load,std::memory_order_relaxed);
        if(load>1000)deadlineMisses.fetch_add(1,std::memory_order_relaxed);
    }
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}
void error(AAudioStream*,void*,aaudio_result_t e){fault.store(e);}
void stop(){
    if(stream){AAudioStream_requestStop(stream);AAudioStream_close(stream);stream=nullptr;}
    synth.reset();for(auto &c:memoryCounts)c.store(0);pending.clear();head.store(0);tail.store(0);overflow.store(false);
    renderGeneration=generation.load();tempo.store(0);transport.store(0);
}
}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_NativeAudio_start(JNIEnv*,jclass,jint device){
    stop();fault.store(0);dropped.store(0);peakLoad.store(0);deadlineMisses.store(0);
    AAudioStreamBuilder* b=nullptr;
    auto rc=AAudio_createStreamBuilder(&b);if(rc!=AAUDIO_OK)return rc;
    AAudioStreamBuilder_setDirection(b,AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setChannelCount(b,2);
    AAudioStreamBuilder_setFormat(b,AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setPerformanceMode(b,AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(b,AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setUsage(b,AAUDIO_USAGE_MEDIA);
    AAudioStreamBuilder_setContentType(b,AAUDIO_CONTENT_TYPE_MUSIC);
    if(device!=0)AAudioStreamBuilder_setDeviceId(b,device);
    AAudioStreamBuilder_setDataCallback(b,render,nullptr);
    AAudioStreamBuilder_setErrorCallback(b,error,nullptr);
    rc=AAudioStreamBuilder_openStream(b,&stream);AAudioStreamBuilder_delete(b);
    if(rc!=AAUDIO_OK){stream=nullptr;return rc;}
    if(AAudioStream_getFormat(stream)!=AAUDIO_FORMAT_PCM_FLOAT||AAudioStream_getChannelCount(stream)!=2){
        stop();return AAUDIO_ERROR_INVALID_FORMAT;
    }
    if(device!=0&&AAudioStream_getDeviceId(stream)!=device){stop();return AAUDIO_ERROR_UNAVAILABLE;}
    rate=AAudioStream_getSampleRate(stream);synth=std::make_unique<ld::Synth>(rate,userLoaded?&userFrames:nullptr,customLoaded?&customWeights:nullptr);
    AAudioStream_setBufferSizeInFrames(stream,2*AAudioStream_getFramesPerBurst(stream));
    rc=AAudioStream_requestStart(stream);if(rc!=AAUDIO_OK){stop();return rc;}
    return rate;
}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_stop(JNIEnv*,jclass){stop();}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_flush(JNIEnv*,jclass){generation.fetch_add(1,std::memory_order_acq_rel);}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_NativeAudio_send(JNIEnv*,jclass,jint s,jint a,jint b,jlong timestamp){
    if(!stream)return;
    const unsigned h=head.load(std::memory_order_relaxed),next=(h+1)%cap;
    if(next==tail.load(std::memory_order_acquire)){dropped.fetch_add(1);overflow.store(true,std::memory_order_release);return;}
    const int64_t now=nowNs();
    // Android MIDI timestamps use CLOCK_MONOTONIC. A zero timestamp means now.
    const int64_t when=timestamp<=0?now:std::min<int64_t>(timestamp,now+250000000LL);
    queue[h]={{s,a,b},when,++sequence,generation.load(std::memory_order_acquire)};
    head.store(next,std::memory_order_release);
}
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
