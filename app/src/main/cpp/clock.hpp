#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
namespace ld {
struct ClockSnapshot {
    int64_t last=0,anchor=0,periodNs=0;
    unsigned nextTick=0,positionTick=0,valid=0;
    bool running=false;
};
inline bool isTransport(int s){return s==0xf2||s==0xf8||s==0xfa||s==0xfb||s==0xfc||s==0xff;}
class MidiClock {
    int64_t last=0,anchor=0;
    unsigned positionTick=0;
    double period=0;
    int valid=0;
    unsigned tick=0,barTick=0;
    double barPosition=0;
    double phase=0;
    double silence=1.e9;
    bool running=false;
public:
    void reset(){*this=MidiClock{};}
    void message(int status,int a,int b,int64_t ns){
        if(status==0xfa){running=true;tick=0;phase=0;barTick=0;barPosition=0;positionTick=0;anchor=ns;}
        else if(status==0xfb){running=true;anchor=ns;}
        else if(status==0xfc){running=false;anchor=ns;}
        else if(status==0xff){reset();}
        else if(status==0xf2){barTick=(unsigned(a+128*b)*6)%96;tick=barTick%24;phase=tick/24.0;barPosition=barTick/24.0;positionTick=barTick;anchor=ns;}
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
            if(running){phase=tick/24.0;tick=(tick+1)%24;barPosition=barTick/24.0;positionTick=barTick;anchor=ns;barTick=(barTick+1)%96;}
        }
    }
    ClockSnapshot snapshot()const{
        return {last,anchor,int64_t(period*1.e9+.5),barTick,positionTick,unsigned(valid),running};
    }
    void restore(const ClockSnapshot& s,int64_t now){
        reset();
        last=s.last;anchor=s.anchor;period=double(s.periodNs)*1.e-9;
        valid=int(s.valid);running=s.running;
        barTick=s.nextTick%96;tick=barTick%24;positionTick=s.positionTick%96;
        barPosition=positionTick/24.0;phase=(positionTick%24)/24.0;
        // Age from real receipt time; no synthetic Start or invented pulses.
        silence=last?std::max(0.,double(now-last)*1.e-9):1.e9;
        if(active()&&anchor>0){
            double elapsed=std::clamp(double(now-anchor)*1.e-9,0.,std::max(.5,period*6));
            double step=elapsed/(period*24);
            barPosition+=step;barPosition-=4*std::floor(barPosition/4);
            phase=barPosition-std::floor(barPosition);
        }
    }
    bool locked()const{return valid>=2 && period>0 && silence<std::max(.5,period*6);}
    bool active()const{return running&&locked();}
    bool isRunning()const{return running;}
    double bpm()const{return locked()?60./(24*period):0;}
    double beatPhase()const{return phase;}
    double barBeats()const{return barPosition;}
    float tremolo(int division)const{
        if(!active())return 1.f;
        constexpr double rates[]={.25,.5,1,2,4};
        double pos=division==2?phase:barPosition*rates[std::clamp(division,0,4)];
        return float(.5+.5*std::cos(6.283185307179586*pos));
    }
    float advance(double seconds){
        if(active()){
            double step=seconds/(period*24);phase+=step;phase-=std::floor(phase);
            barPosition+=step;barPosition-=4*std::floor(barPosition/4);
        }
        silence+=seconds;
        // A stopped or absent clock must never attenuate an otherwise playable patch.
        return active()?float(.5+.5*std::cos(6.283185307179586*phase)):1.f;
    }
};
}
