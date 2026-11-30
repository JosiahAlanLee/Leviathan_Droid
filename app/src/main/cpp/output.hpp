#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>

namespace ld {
inline int16_t pcm16(float x){
    if(!std::isfinite(x))return 0;
    x=std::clamp(x,-1.f,1.f);
    return static_cast<int16_t>(std::lround(x*(x<0?32768.f:32767.f)));
}
inline void convertPcm16(const float* source,int16_t* dest,int samples){
    for(int i=0;i<samples;i++)dest[i]=pcm16(source[i]);
}
// Fixed low-level reference signal, independent of all synthesis engines,
// patch settings, modulation, envelopes, master soft limiter and capture.
class ReferenceTone {
    int route=0,total=0,remaining=0,ramp=1;
    double phase=0,step=0;
public:
    void start(int mode,int rate){
        *this=ReferenceTone{};
        if(mode<1||mode>3||rate<=0)return;
        route=mode;total=remaining=3*rate;ramp=std::max(1,rate/50);
        step=440.0/rate;
    }
    bool active()const{return remaining>0;}
    void stop(){remaining=0;route=0;}
    void render(float* out,int frames){
        for(int i=0;i<frames;i++){
            float v=0;
            if(remaining>0){
                int edge=std::min(total-remaining,remaining-1);
                float envelope=std::clamp(float(edge)/ramp,0.f,1.f);
                v=.0630957344f*envelope*float(std::sin(6.283185307179586*phase));
                phase+=step;phase-=std::floor(phase);--remaining;
            }
            out[2*i]=route==3?0.f:v;
            out[2*i+1]=route==2?0.f:v;
        }
    }
};
}
