#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
namespace ld {
class MidiClock {
    int64_t last=0;
    double period=0;
    int valid=0;
    unsigned tick=0;
    double phase=0;
    double silence=1.e9;
    bool running=false;
public:
    void reset(){*this=MidiClock{};}
    void message(int status,int a,int b,int64_t ns){
        if(status==0xfa){running=true;tick=0;phase=0;}
        else if(status==0xfb){running=true;}
        else if(status==0xfc){running=false;}
        else if(status==0xff){reset();}
        else if(status==0xf2){tick=(unsigned(a+128*b)*6)%24;phase=tick/24.0;}
        else if(status==0xf8){
            if(last && ns>last){
                const double dt=double(ns-last)*1.e-9;
                // 20–360 BPM; long gaps invalidate lock rather than skew tempo.
                if(dt>=60./(360*24) && dt<=60./(20*24)){
                    period=valid?period*.85+dt*.15:dt;
                    valid=std::min(valid+1,8);
                }else{valid=0;period=0;}
            }
            if(ns>last)last=ns;
            silence=0;
            if(running){phase=tick/24.0;tick=(tick+1)%24;}
        }
    }
    bool locked()const{return valid>=2 && silence<std::max(.5,period*6);}
    bool active()const{return running&&locked();}
    bool isRunning()const{return running;}
    double bpm()const{return locked()?60./(24*period):0;}
    double beatPhase()const{return phase;}
    float advance(double seconds){
        if(active()){phase+=seconds/(period*24);phase-=std::floor(phase);}
        silence+=seconds;
        // A stopped or absent clock must never attenuate an otherwise playable patch.
        return active()?float(.5+.5*std::cos(6.283185307179586*phase)):1.f;
    }
};
}
