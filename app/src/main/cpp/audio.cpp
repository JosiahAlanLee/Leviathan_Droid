#include "synth.hpp"
#include <aaudio/AAudio.h>
#include <jni.h>
#include <atomic>
#include <memory>
namespace {
AAudioStream* stream=nullptr;
std::unique_ptr<ld::Synth> synth;
constexpr unsigned cap=1024;
std::array<ld::Event,cap> queue{};
std::atomic<unsigned> head{0},tail{0};
std::atomic<bool> overflow{false};
std::atomic<int> fault{0};
// JNI entry points are serialized by Java. Only the callback reads the queue.
aaudio_data_callback_result_t render(AAudioStream*,void*,void* data,int32_t frames){
    if(overflow.exchange(false,std::memory_order_acq_rel)){
        tail.store(head.load(std::memory_order_acquire),std::memory_order_release);
        synth->panic();
    }
    unsigned t=tail.load(std::memory_order_relaxed);
    const unsigned h=head.load(std::memory_order_acquire);
    for(unsigned i=0;t!=h&&i<256;i++,t=(t+1)%cap)synth->event(queue[t]);
    tail.store(t,std::memory_order_release);
    synth->render(static_cast<float*>(data),frames);
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}
void error(AAudioStream*,void*,aaudio_result_t e){fault.store(e);}
void stop(){
    if(stream){AAudioStream_requestStop(stream);AAudioStream_close(stream);stream=nullptr;}
    synth.reset();head.store(0);tail.store(0);overflow.store(false);
}
}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_MainActivity_startAudio(JNIEnv*,jclass){
    stop();fault.store(0);
    AAudioStreamBuilder* b=nullptr;
    auto rc=AAudio_createStreamBuilder(&b);
    if(rc!=AAUDIO_OK)return rc;
    AAudioStreamBuilder_setDirection(b,AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setChannelCount(b,2);
    AAudioStreamBuilder_setFormat(b,AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setPerformanceMode(b,AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(b,AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setDataCallback(b,render,nullptr);
    AAudioStreamBuilder_setErrorCallback(b,error,nullptr);
    rc=AAudioStreamBuilder_openStream(b,&stream);
    AAudioStreamBuilder_delete(b);
    if(rc!=AAUDIO_OK){stream=nullptr;return rc;}
    if(AAudioStream_getFormat(stream)!=AAUDIO_FORMAT_PCM_FLOAT||AAudioStream_getChannelCount(stream)!=2){
        stop();return AAUDIO_ERROR_INVALID_FORMAT;
    }
    int rate=AAudioStream_getSampleRate(stream);
    synth=std::make_unique<ld::Synth>(rate);
    AAudioStream_setBufferSizeInFrames(stream,2*AAudioStream_getFramesPerBurst(stream));
    rc=AAudioStream_requestStart(stream);
    if(rc!=AAUDIO_OK){stop();return rc;}
    return rate;
}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_MainActivity_stopAudio(JNIEnv*,jclass){stop();}
extern "C" JNIEXPORT void JNICALL Java_org_leviathan_droid_MainActivity_send(JNIEnv*,jclass,jint s,jint a,jint b){
    if(!stream)return;
    unsigned h=head.load(std::memory_order_relaxed),next=(h+1)%cap;
    if(next==tail.load(std::memory_order_acquire)){overflow.store(true,std::memory_order_release);return;}
    queue[h]={s,a,b};head.store(next,std::memory_order_release);
}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_MainActivity_audioFault(JNIEnv*,jclass){return fault.load();}
extern "C" JNIEXPORT jint JNICALL Java_org_leviathan_droid_MainActivity_xruns(JNIEnv*,jclass){return stream?AAudioStream_getXRunCount(stream):-1;}
