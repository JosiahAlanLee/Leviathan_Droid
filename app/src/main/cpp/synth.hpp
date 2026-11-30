#pragma once
#include <array>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include "clock.hpp"

namespace ld {
constexpr float tau = 6.283185307179586f;
inline float clamp(float x,float lo,float hi){return std::max(lo,std::min(hi,x));}
inline float wrap(float x){return x-std::floor(x);}
struct Event { int status, a, b; };
struct Part {
    float alpha=.25f, beta=.35f, a=.25f,b=.35f, gain=.7f, bend=0;
    int engine=0;
    float syncDepth=0,sync=0;
};
struct Voice {
    bool active=false, gate=false;
    int note=0, part=0;
    uint64_t age=0;
    float phase=0, mod=0, aux=0, env=0, vel=0, freq=0, last=0;
};
class Synth {
    std::array<Voice,32> voices{};
    std::array<Part,4> parts{};
    uint64_t age=0;
    float sr=48000;
    MidiClock clock;
    float clockGain=1;
public:
    explicit Synth(float rate=48000):sr(rate) {
        for(int i=0;i<4;i++) parts[i].engine=i;
    }
    void panic(){for(auto &v:voices)v=Voice{};}
    void resetClock(){clock.reset();}
    int bpmMilli()const{return int(clock.bpm()*1000+.5);}
    bool clockRunning()const{return clock.isRunning();}
    void timedEvent(Event e,int64_t ns){clock.message(e.status,e.a,e.b,ns);event(e);}
    void event(Event e) {
        if(e.status==0xfc || e.status==0xff){panic();return;}
        if(e.status>=0xf0)return;
        int ch=e.status&15, op=e.status&0xf0;
        if(ch>=4 || e.a<0 || e.a>127 || e.b<0 || e.b>127) return;
        auto &p=parts[ch];
        if(op==0x90 && e.b>0){
            Voice* v=nullptr;
            // Each part owns eight voices: a busy part cannot steal another part.
            for(int i=ch*8;i<ch*8+8;i++) if(!voices[i].active){v=&voices[i];break;}
            if(!v){
                v=&voices[ch*8];
                for(int i=ch*8;i<ch*8+8;i++){
                    auto &w=voices[i];
                    if((v->gate && !w.gate) || (v->gate==w.gate && w.age<v->age))v=&w;
                }
            }
            *v=Voice{};v->active=v->gate=true;v->part=ch;v->note=e.a;v->age=++age;
            v->vel=e.b/127.f;v->freq=440.f*std::pow(2.f,(e.a-69)/12.f);
        }else if(op==0x80 || (op==0x90 && e.b==0)){
            // Release oldest held instance of this note, supporting repeated note-ons.
            Voice* v=nullptr;
            for(auto &w:voices) if(w.active&&w.gate&&w.part==ch&&w.note==e.a&&(!v||w.age<v->age))v=&w;
            if(v)v->gate=false;
        }else if(op==0xb0){
            if(e.a==16)p.alpha=e.b/127.f;
            if(e.a==17)p.beta=e.b/127.f;
            if(e.a==7)p.gain=e.b/127.f;
            if(e.a==18)p.syncDepth=e.b/127.f;
            if(e.a==120 || e.a==123) for(auto &v:voices) if(v.part==ch){if(e.a==120)v=Voice{};else v.gate=false;}
            if(e.a==121){p.alpha=.25f;p.beta=.35f;p.gain=.7f;p.bend=0;p.syncDepth=0;}
        }else if(op==0xe0){
            p.bend=((e.a+128*e.b)-8192)/8192.f;
        }else if(op==0xc0){
            p.engine=e.a%4;
        }
    }
    void render(float* out,int frames){
        const float smooth=1.f-std::exp(-1.f/(.012f*sr));
        const float attack=1.f-std::exp(-1.f/(.004f*sr));
        const float release=std::exp(-1.f/(.085f*sr));
        std::array<float,4> bend{};
        for(int i=0;i<4;i++)bend[i]=std::pow(2.f,parts[i].bend/6.f);
        for(int n=0;n<frames;n++){
            float l=0,r=0;
            clockGain+=(clock.advance(1.0/sr)-clockGain)*smooth;
            for(auto &p:parts){p.a+=(p.alpha-p.a)*smooth;p.b+=(p.beta-p.b)*smooth;p.sync+=(p.syncDepth-p.sync)*smooth;}
            for(auto &v:voices){
                if(!v.active)continue;
                auto &p=parts[v.part];
                if(v.gate)v.env+=(1-v.env)*attack;
                else {v.env*=release;if(v.env<.0001f){v.active=false;continue;}}
                float inc=std::min(.20f,v.freq*bend[v.part]/sr);
                v.phase=wrap(v.phase+inc);
                float y=0;
                switch(p.engine){
                case 0: { // folded phase distortion
                    float knee=.12f+.76f*p.a;
                    float ph=v.phase<knee?.5f*v.phase/knee:.5f+.5f*(v.phase-knee)/(1-knee);
                    float s=std::sin(tau*ph);
                    y=std::sin(s*(1.57f+5.f*p.b));
                    break;
                }
                case 1: { // two-operator FM with interpolated ratio
                    v.mod=wrap(v.mod+std::min(.35f,inc*(1.f+5.f*p.b)));
                    y=std::sin(tau*v.phase+(0.1f+7.f*p.a)*std::sin(tau*v.mod));
                    break;
                }
                case 2: { // inharmonic additive resonator-like bank
                    v.mod=wrap(v.mod+std::min(.35f,inc*(2.01f+1.5f*p.a)));
                    v.aux=wrap(v.aux+std::min(.4f,inc*(3.79f+2.f*p.b)));
                    y=.57f*std::sin(tau*v.phase)+.28f*std::sin(tau*v.mod)+.15f*std::sin(tau*v.aux);
                    break;
                }
                default: { // bounded phase-feedback oscillator
                    v.mod=wrap(v.mod+std::min(.35f,inc*(.5f+3.f*p.b)));
                    y=std::sin(tau*v.phase+3.f*p.a*v.last+1.5f*p.b*std::sin(tau*v.mod));
                    v.last=y;break;
                }}
                y*=v.env*v.vel*p.gain*.10f*(1-p.sync*(1-clockGain));
                float pan=.2f+.2f*v.part;
                l+=y*(1-pan);r+=y*pan;
            }
            out[n*2]=.8f*std::tanh(l);out[n*2+1]=.8f*std::tanh(r);
        }
    }
};
}
