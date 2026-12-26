#pragma once
#include <array>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include "clock.hpp"
#include "program.hpp"
#include "coupling.hpp"
#include "neural.hpp"
#include "memory.hpp"
#include "recurrent.hpp"
#include "stereo.hpp"

namespace ld {
constexpr float tau = 6.283185307179586f;
inline float clamp(float x,float lo,float hi){return std::max(lo,std::min(hi,x));}
inline float wrap(float x){return x-std::floor(x);}
struct Event { int status, a, b; };
struct Part {
    float alpha=.25f, beta=.35f, a=.25f,b=.35f, gain=.7f, bend=0;
    int engine=0;
    bool pedal=false;
    float syncDepth=0,sync=0,dividedGain=1;
    Program program;
    std::array<float,4> target{32/127.f,45/127.f,64/127.f,64/127.f},value{.25f,.35f,64/127.f,64/127.f};
    float g=0,k=1;
    NeuralState neural;
    RecurrentState recurrent;
    ImprintState imprint;
    void update(){target=program.target();}
};
struct Voice {
    bool active=false, gate=false;
    bool decaying=false; // attack finished, falling to the sustain level
    bool sustained=false; // key released, gate held open by the pedal
    int note=0, part=0;
    uint64_t age=0;
    float phase=0, mod=0, aux=0, env=0, vel=0, freq=0, last=0;
    float stolen=0,previous=0;
    int engine=0;
    GraphState graph;
    Lattice lattice;
    GranularVoice granular;
};
class Synth {
    std::array<Voice,32> voices{};
    std::array<Part,4> parts{};
    uint64_t age=0;
    float sr=48000;
    MidiClock clock;
    WaveRom rom;
    Coupling coupling;
    SpectralDecoder decoder;
    std::array<AudioMemory,4> memories;
    ImprintAnalyzer analyzer;
    unsigned controlTick=0;
    std::array<std::array<float,128>,4> scope{};
    unsigned scopeCursor=0,scopeVersion=0;
    bool collectScope=true;
    float clockGain=1;
    uint32_t stereoWord=centeredStereo;
    std::array<StereoGains,4> stereo=stereoMix(centeredStereo);
    void setPedal(int part,bool down){
        parts[part].pedal=down;
        if(!down)for(auto &v:voices)if(v.part==part&&v.sustained)v.gate=v.sustained=false;
    }
    // Steal released notes first, then pedal-held ones, then keys still down.
    static int stealRank(const Voice& v){return !v.gate?0:v.sustained?1:2;}
public:
    explicit Synth(float rate=48000,const UserFrames* user=nullptr,const Weights* custom=nullptr):sr(rate),rom(user),decoder(custom),memories{AudioMemory(rate),AudioMemory(rate),AudioMemory(rate),AudioMemory(rate)} {
        for(int i=0;i<4;i++){parts[i].engine=i;parts[i].program.set(0,i);}
    }
    void panic(){for(auto &v:voices)v=Voice{};for(auto &p:parts){p.pedal=false;p.neural=NeuralState{};p.recurrent.reset();p.imprint=ImprintState{};}coupling.clearFeedback();}
    void resetClock(){clock.reset();coupling.reset();}
    void restoreClock(const ClockSnapshot& state,int64_t now){
        clock.restore(state,now);coupling.resumeTransport(clock.isRunning());
        clockGain=clock.tremolo(2);
        for(auto &p:parts)p.dividedGain=clock.tremolo(p.program.v[37]);
    }
    float clockTremolo(int division)const{return clock.tremolo(division);}
    double clockBarBeats()const{return clock.barBeats();}
    std::array<int,7> activeEngineCounts()const{
        std::array<int,7> result{};
        for(const auto &v:voices)if(v.active&&v.engine>=0&&v.engine<7)++result[v.engine];
        return result;
    }
    void setScopeCollection(bool enabled){collectScope=enabled;}
    void setStereo(uint32_t word){if(word!=stereoWord){stereoWord=word;stereo=stereoMix(word);}}
    void advanceReferenceClock(int frames){clock.advance(double(frames)/sr);}
    unsigned traceVersion()const{return scopeVersion;}
    float trace(int part,int sample)const{return scope[part][(scopeCursor+unsigned(sample))%128];}
    size_t memoryCount(int part)const{return memories[std::clamp(part,0,3)].count();}
    uint8_t byteWord(int part)const{return coupling.word(part);}
    void setLanWord(int word){coupling.setLanWord(word);}
    std::array<float,15> modBus()const{
        std::array<float,15> out{};
        // Maximum actual voice envelope per part (unipolar), delayed taps
        // (bipolar), part-one dynamics and beat phase, then four registers.
        for(const auto &v:voices)if(v.active)out[v.part]=std::max(out[v.part],v.env);
        for(int i=0;i<4;i++)out[4+i]=coupling.delayed(i);
        for(int i=0;i<7;i++)out[8+i]=coupling.externalSource(5+i);
        return out;
    }
    int bpmMilli()const{return int(clock.bpm()*1000+.5);}
    bool clockRunning()const{return clock.isRunning();}
    void timedEvent(Event e,int64_t ns){clock.message(e.status,e.a,e.b,ns);event(e);}
    void event(Event e) {
        if(e.status==0xfc || e.status==0xff){
            // Actual MIDI transport messages, unlike a local voice panic.
            panic();coupling.reset();
            if(e.status==0xff)clock.reset();
            else if(clock.isRunning())clock.message(0xfc,0,0,0);
            return;
        }
        if(e.status>=0x110&&e.status<=0x113){memories[e.status&3].clear();for(auto &p:parts)p.imprint=ImprintState{};return;}
        if(e.status>=0x100&&e.status<=0x103){int ch=e.status&3;auto &p=parts[ch];p.program.set(e.a,e.b);p.update();if(e.a==34)coupling.seed(ch,p.program.v[34]);return;}
        if(e.status>=0xf0){coupling.midi(e.status,parts);return;}
        int ch=e.status&15, op=e.status&0xf0;
        if(ch>=4 || e.a<0 || e.a>127 || e.b<0 || e.b>127) return;
        auto &p=parts[ch];
        if(op==0x90 && e.b>0){
            // Restriking a pedalled note replaces it instead of stacking voices.
            for(int i=ch*8;i<ch*8+8;i++)if(voices[i].sustained&&voices[i].note==e.a)voices[i].gate=voices[i].sustained=false;
            Voice* v=nullptr;
            // Each part owns eight voices: a busy part cannot steal another part.
            for(int i=ch*8;i<ch*8+8;i++) if(!voices[i].active){v=&voices[i];break;}
            if(!v){
                v=&voices[ch*8];
                for(int i=ch*8;i<ch*8+8;i++){
                    auto &w=voices[i];
                    const int a=stealRank(w),b=stealRank(*v);
                    if(a<b || (a==b && w.age<v->age))v=&w;
                }
            }
            float tail=v->active?v->previous:0;
            *v=Voice{};v->active=v->gate=true;v->part=ch;v->note=e.a;v->age=++age;
            v->stolen=tail;v->engine=p.engine;
            v->granular.seed(uint32_t(v->age)*0x9e3779b9u^uint32_t(p.program.v[34]+1)*0x85ebca6bu^uint32_t(ch+1));
            v->vel=e.b/127.f;v->freq=440.f*std::pow(2.f,(e.a-69)/12.f);
        }else if(op==0x80 || (op==0x90 && e.b==0)){
            // Release oldest held instance of this note, supporting repeated note-ons.
            Voice* v=nullptr;
            for(auto &w:voices) if(w.active&&w.gate&&!w.sustained&&w.part==ch&&w.note==e.a&&(!v||w.age<v->age))v=&w;
            if(v){if(p.pedal)v->sustained=true;else v->gate=false;}
        }else if(op==0xb0){
            if(e.a==16){p.alpha=e.b/127.f;p.program.set(1,e.b);p.update();}
            if(e.a==17){p.beta=e.b/127.f;p.program.set(2,e.b);p.update();}
            if(e.a==7)p.gain=e.b/127.f;
            if(e.a==18)p.syncDepth=e.b/127.f;
            if(e.a==64)setPedal(ch,e.b>=64);
            if(e.a==120 || e.a==123) for(auto &v:voices) if(v.part==ch){if(e.a==120)v=Voice{};else v.gate=v.sustained=false;}
            if(e.a==121){setPedal(ch,false);p.alpha=.25f;p.beta=.35f;p.gain=.7f;p.bend=0;p.syncDepth=0;p.program.set(1,32);p.program.set(2,44);p.update();}
        }else if(op==0xe0){
            p.bend=((e.a+128*e.b)-8192)/8192.f;
        }else if(op==0xc0){
            p.engine=e.a%engineCount;p.program.set(0,p.engine);
        }
    }
    void render(float* out,int frames){
        const float smooth=1.f-std::exp(-1.f/(.012f*sr));
        struct Envelope{float attack,decay,sustain,release;};
        std::array<Envelope,4> envelope{};
        for(int i=0;i<4;i++){
            const auto &e=parts[i].program.v;
            envelope[i]={1.f-std::exp(-1.f/(attackTime(e[44])*sr)),1.f-std::exp(-1.f/(decayTime(e[45])*sr)),
                sustainLevel(e[46]),std::exp(-1.f/(decayTime(e[47])*sr))};
        }
        const float stealDecay=std::exp(-1.f/(.003f*sr)),dcCoef=1-std::exp(-twopi*12/sr);
        std::array<float,4> bend{};
        for(int i=0;i<4;i++)bend[i]=std::pow(2.f,parts[i].bend/6.f);
        for(int n=0;n<frames;n++){
            float l=0,r=0;
            clockGain+=(clock.advance(1.0/sr)-clockGain)*smooth;
            for(auto &p:parts){p.a+=(p.alpha-p.a)*smooth;p.b+=(p.beta-p.b)*smooth;p.sync+=(p.syncDepth-p.sync)*smooth;for(int j=0;j<4;j++)p.value[j]+=(p.target[j]-p.value[j])*smooth;}
            for(auto &p:parts){
                float goal=p.program.v[37]==2?clockGain:clock.tremolo(p.program.v[37]);
                if(p.program.v[37]==2)p.dividedGain=goal;
                else p.dividedGain+=(goal-p.dividedGain)*smooth;
            }
            auto mods=coupling.begin(parts,sr,smooth,float(clock.beatPhase()),clock.active());
            PartSignals sum{};
            const unsigned tick=controlTick++;
            if((tick&15)==0)for(int c=0;c<4;c++){
                auto &p=parts[c];
                float hz=std::min(sr*.40f,30.f*std::pow(600.f,unit(p.value[0]+.5f*mods[c][0])));
                p.g=std::tan(pi*hz/sr);p.k=2.f-1.7f*unit(p.value[3]+.5f*mods[c][3]);
            }
            if((tick&(neuralInterval-1))==0)for(int c=0;c<4;c++){
                auto &p=parts[c];bool used=false;
                if((p.program.v[9]==6||p.program.v[9]==9)&&p.program.v[36]>0)
                    for(int i=c*8;i<c*8+8;i++)if(voices[i].active&&voices[i].engine==6){used=true;break;}
                if(used){
                    std::array<float,4> latent{};
                    for(int j=0;j<4;j++)latent[j]=unit(p.value[j]+.5f*mods[c][j]);
                    if(p.program.v[9]==9)latent=p.recurrent.advance(latent,double(neuralInterval)/sr,p.program.v[43]/127.f);
                    else p.recurrent.reset();
                    p.neural.target(decoder.decode(latent),p.program.v[36]/127.f);
                }else if(p.neural.active){
                    p.recurrent.reset();
                    if(p.neural.mix>0.00001f)p.neural.target(Spectrum{},0);
                    else p.neural=NeuralState{};
                }
            }
            if((tick&255)==0)for(int c=0;c<4;c++){
                auto &p=parts[c];bool used=false;
                if(p.program.v[9]==8)for(int i=c*8;i<c*8+8;i++)if(voices[i].active&&voices[i].engine==6){used=true;break;}
                if(used){
                    int bank=p.program.v[39]==4?c:p.program.v[39];
                    const auto &mem=memories[bank];
                    p.imprint.target(analyzer.analyze(mem,unit(p.value[0]+.5f*mods[c][0]),unit(p.value[1]+.5f*mods[c][1])),
                        bank,mem.version(),unit(p.value[3]+.5f*mods[c][3]));
                }else p.imprint=ImprintState{};
            }
            for(auto &p:parts){if(p.neural.active)p.neural.advance();p.imprint.advance();}
            for(auto &v:voices){
                if(!v.active)continue;
                auto &p=parts[v.part];
                const auto &shape=envelope[v.part];
                if(!v.gate){v.env*=shape.release;if(v.env<.0001f){v.active=false;continue;}}
                else if(v.decaying||(shape.sustain<1&&v.env>=.98f)){
                    v.decaying=true;v.env+=(shape.sustain-v.env)*shape.decay;
                    // A plucked note that has died away frees its voice while the key is down.
                    if(shape.sustain==0&&v.env<.0001f){v.active=false;continue;}
                }else v.env+=(1-v.env)*shape.attack;
                float inc=std::min(.20f,v.freq*bend[v.part]/sr);
                v.phase=wrap(v.phase+inc);
                float y=0;
                const auto &m=mods[v.part];
                const float x=unit(p.value[0]+.5f*m[0]),b=unit(p.value[1]+.5f*m[1]),z=unit(p.value[2]+.5f*m[2]),w=unit(p.value[3]+.5f*m[3]);
                const float phase=wrap(v.phase+.25f*m[4]);
                switch(v.engine){
                case 0: { // folded phase distortion
                    float knee=.12f+.76f*x;
                    float ph=phase<knee?.5f*phase/knee:.5f+.5f*(phase-knee)/(1-knee);
                    float s=std::sin(tau*ph);
                    y=std::sin(s*(1.57f+5.f*b));
                    break;
                }
                case 1: { // two-operator FM with interpolated ratio
                    v.mod=wrap(v.mod+std::min(.35f,inc*(1.f+5.f*b)));
                    y=std::sin(tau*phase+(0.1f+7.f*x)*std::sin(tau*v.mod));
                    break;
                }
                case 2: { // inharmonic additive resonator-like bank
                    v.mod=wrap(v.mod+std::min(.35f,inc*(2.01f+1.5f*x)));
                    v.aux=wrap(v.aux+std::min(.4f,inc*(3.79f+2.f*b)));
                    y=.57f*std::sin(tau*phase)+.28f*std::sin(tau*v.mod)+.15f*std::sin(tau*v.aux);
                    break;
                }
                case 3: { // bounded phase-feedback oscillator
                    v.mod=wrap(v.mod+std::min(.35f,inc*(.5f+3.f*b)));
                    y=std::sin(tau*phase+3.f*x*v.last+1.5f*b*std::sin(tau*v.mod));
                    v.last=y;break;
                }
                case 4:
                    y=rom.read(p.program.v[12],x,phase,inc);break;
                case 5: {
                    float step=std::min(.45f,inc*(1+3*z));v.mod=wrap(v.mod+step);
                    float a=rom.read(p.program.v[12],x,phase,inc);
                    float q=rom.read((p.program.v[12]+1)%9,unit(x+.4f*(2*w-1)),v.mod,step);
                    y=blend(a,q,b);break;
                }
                default: {
                    float step=std::min(.45f,inc*(1+3*z));v.mod=wrap(v.mod+step);
                    float aux=sn(v.mod),source=0;
                    switch(p.program.v[9]){
                    case 1:source=saw(phase,inc);break;
                    case 2:source=rom.read(p.program.v[12],x,phase,inc);break;
                    case 3:source=std::sin(tau*phase+4*x*aux);break;
                    case 4:source=v.lattice.step(v.phase,inc,z,w,.35f+.65f*x);break;
                    case 5:source=v.lattice.oscillator(phase,inc,x,z,w);break;
                    case 6:case 9:source=p.neural.sample(phase,inc);break;
                    case 7:{
                        int bank=p.program.v[39]==4?v.part:p.program.v[39];
                        source=v.granular.sample(memories[bank],bank,sr,v.freq*bend[v.part]/261.625565f,x,b,z,w,p.program.v[41]!=0);
                        break;
                    }
                    case 8:source=p.imprint.sample(wrap(phase+.25f*(z-.5f)),inc);break;
                    default:source=sn(phase);break;
                    }
                    y=v.graph.process(source,aux,p.program.v[10],p.program.v[11],b,p.g,p.k,dcCoef);break;
                }}
                y*=v.env*v.vel*p.gain*.10f*(1-p.sync*(1-p.dividedGain))*(1+.5f*m[5]);
                if(!std::isfinite(y)){v=Voice{};continue;}
                y+=v.stolen;v.stolen*=stealDecay;v.previous=y;
                const auto& pan=stereo[v.part];
                l+=y*pan.left;r+=y*pan.right;sum[v.part]+=y;
            }
            // All readers finish before any bank is written; same-sample recursion is impossible.
            for(int c=0;c<4;c++)if(parts[c].program.v[38]){
                int source=parts[c].program.v[42]==4?c:parts[c].program.v[42];
                memories[c].capture(sum[source],parts[c].program.v[38],parts[c].program.v[40]/127.f,dcCoef);
            }
            if(collectScope&&(tick&7)==0){
                for(int c=0;c<4;c++)scope[c][scopeCursor]=std::clamp(sum[c],-1.f,1.f);
                if(++scopeCursor==128){scopeCursor=0;++scopeVersion;}
            }
            coupling.end(sum,dcCoef);
            out[n*2]=l==0?0.f:.8f*std::tanh(l);out[n*2+1]=r==0?0.f:.8f*std::tanh(r);
        }
    }
};
}
