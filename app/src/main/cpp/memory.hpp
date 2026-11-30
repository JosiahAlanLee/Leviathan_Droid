#pragma once
#include "program.hpp"
#include <vector>
#include <array>
#include <cstdint>
#include <cmath>
namespace ld {
// Storage is allocated on stream creation, never in a render callback.
class AudioMemory {
    std::vector<float> samples;
    uint64_t head=0;
    size_t used=0;
    float dc=0;
    unsigned generation=0;
public:
    explicit AudioMemory(float rate=48000):samples(size_t(2*std::clamp(rate,8000.f,192000.f)),0){}
    size_t capacity()const{return samples.size();}
    size_t count()const{return used;}
    uint64_t end()const{return head;}
    uint64_t begin()const{return head-used;}
    unsigned version()const{return generation;}
    // Logical invalidation; no large memset in the audio callback.
    void clear(){used=0;dc=0;++generation;}
    void capture(float input,int mode,float retention,float dcCoef){
        if(mode==0)return;
        if(!std::isfinite(input))input=0;
        float clean=input-dc;dc+=dcCoef*clean;
        float current=std::tanh(2.f*clean);
        size_t index=size_t(head%samples.size());
        // Only initialized, currently valid cells may be reused.
        float old=used==samples.size()?samples[index]:0.f;
        float keep=mode==2?.85f*unit(retention):0.f;
        samples[index]=std::clamp((1-keep)*current+keep*old,-1.f,1.f);
        ++head;used=std::min(used+1,samples.size());
    }
    float read(double pos)const{
        if(!std::isfinite(pos)||used==0||pos<double(begin())||pos>double(head-1))return 0;
        uint64_t i=uint64_t(pos),j=std::min(i+1,head-1);
        return blend(samples[size_t(i%samples.size())],samples[size_t(j%samples.size())],float(pos-double(i)));
    }
    // Fit a complete grain in the available history at spawn. Live capture can
    // subsequently overwrite an old address; read() rejects stale positions.
    double location(float lookback,double span,bool reverse)const{
        if(used<2||span>double(used-1))return -1;
        double start=double(begin()),latest=double(head-1)-span;
        double low=latest-(latest-start)*unit(lookback);
        return reverse?low+span:low;
    }
};
struct Grain {
    double pos=0,step=0;
    int age=0,length=0;
    void reset(){*this=Grain{};}
};
struct GranularVoice {
    std::array<Grain,2> grains{};
    int wait=0,bank=-1;
    unsigned version=0;
    uint32_t random=1;
    void seed(uint32_t value){random=value?value:1;}
    float noise(){random^=random<<13;random^=random>>17;random^=random<<5;return float(random>>8)/8388607.5f-1.f;}
    float sample(const AudioMemory& mem,int source,float rate,float noteRatio,float x,float y,float z,float w,bool reverse){
        if(bank!=source||version!=mem.version()){
            bank=source;version=mem.version();grains={};wait=0;
        }
        if(mem.count()<64){grains={};wait=0;return 0;}
        if(wait<=0){
            Grain* slot=nullptr;
            for(auto &g:grains)if(g.length==0){slot=&g;break;}
            if(slot){
                // 12–180 ms, +/- one octave offset from MIDI note pitch;
                // only two grains per voice, at most 64 concurrent grains.
                double speed=std::clamp(double(noteRatio)*std::exp2(2.0*(z-.5)),.125,4.0);
                int desired=std::max(8,int(rate*(.012f+.168f*y*y)));
                int length=std::min(desired,int((mem.count()-1)/speed)+1);
                if(length>=8){
                    double span=(length-1)*speed;
                    float position=unit(x+.18f*w*noise());
                    double at=mem.location(position,span,reverse);
                    if(at>=0){*slot={at,reverse?-speed:speed,0,length};}
                    wait=std::max(1,int(length*(1-.5f*w)));
                }else wait=16;
            }else wait=1;
        }
        --wait;
        float sum=0;
        for(auto &g:grains){
            if(!g.length)continue;
            float t=float(g.age)/float(g.length-1);
            // Sine-squared window, bounded even with two overlapping grains.
            float window=std::sin(pi*t);window*=window;
            sum+=.5f*window*mem.read(g.pos);
            g.pos+=g.step;
            if(++g.age>=g.length)g.reset();
        }
        return sum;
    }
};
using ImprintCoeffs=std::array<float,16>;
class ImprintAnalyzer {
    std::array<std::array<float,128>,8> sine{},cosine{};
public:
    ImprintAnalyzer(){
        for(int h=1;h<=8;h++)for(int i=0;i<128;i++){
            float win=.5f-.5f*sn(i/128.f+.25f);
            sine[h-1][i]=win*sn(h*i/128.f)/32.f;
            cosine[h-1][i]=win*sn(h*i/128.f+.25f)/32.f;
        }
    }
    ImprintCoeffs analyze(const AudioMemory& mem,float x,float tilt)const{
        ImprintCoeffs out{};
        if(mem.count()<128)return out;
        double pos=mem.location(x,127,false);
        if(pos<0)return out;
        for(int i=0;i<128;i++){
            float v=mem.read(pos+i);
            for(int h=0;h<8;h++){out[2*h]+=v*sine[h][i];out[2*h+1]+=v*cosine[h][i];}
        }
        float norm=0;
        for(int h=0;h<8;h++){
            float gain=std::pow(float(h+1),1.5f*(tilt-.5f));
            out[2*h]*=gain;out[2*h+1]*=gain;
            norm+=std::abs(out[2*h])+std::abs(out[2*h+1]);
        }
        if(norm>.85f)for(auto &v:out)v*=.85f/norm;
        return out;
    }
};
struct ImprintState {
    ImprintCoeffs value{},delta{};
    int remaining=0,bank=-1;
    unsigned version=0;
    void target(const ImprintCoeffs& next,int source,unsigned gen,float persistence){
        if(bank!=source||version!=gen){*this=ImprintState{};bank=source;version=gen;}
        for(int i=0;i<16;i++)delta[i]=(next[i]-value[i])*(1-.9f*persistence)/256.f;
        remaining=256;
    }
    void advance(){if(remaining>0){for(int i=0;i<16;i++)value[i]+=delta[i];--remaining;}}
    float sample(float phase,float inc)const{
        float s0=sn(phase),c0=sn(phase+.25f),s=s0,c=c0,y=0;
        for(int h=1;h<=8;h++){
            float gain=unit((.48f-inc*h)/.08f);if(gain<=0)break;
            y+=gain*(value[2*(h-1)]*s+value[2*(h-1)+1]*c);
            float next=s*c0+c*s0;c=c*c0-s*s0;s=next;
        }
        return y;
    }
};
}
