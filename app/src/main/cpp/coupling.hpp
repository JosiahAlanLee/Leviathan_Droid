#pragma once
#include "program.hpp"
namespace ld {
constexpr int couplingDelay=64;
using PartSignals=std::array<float,4>;
using Modulation=std::array<float,6>;
inline float bipolar(int v){return (v-64)/float(v>=64?63:64);}
inline float safeBipolar(float x){return std::isfinite(x)?std::clamp(x,-1.f,1.f):0.f;}
struct Dynamics {
    uint32_t random=1;
    float chaos=.37f,held=0,phase=0;
    unsigned ticks=0;
    uint8_t word=0;
    void reset(int seed,int part){
        *this=Dynamics{};
        random=uint32_t(seed+1)*0x9e3779b9u ^ uint32_t(part+1)*0x85ebca6bu;
        if(!random)random=1;
        chaos=.15f+.7f*float(random&65535u)/65535.f;
    }
    uint32_t next(){
        random^=random<<13;random^=random>>17;random^=random<<5;return random;
    }
    void step(const Program& p,float input){
        held=float(next()>>8)/8388607.5f-1.f;
        // Logistic map is bounded away from its absorbing endpoints.
        float r=3.55f+.44f*p.v[31]/127.f;
        chaos=std::clamp(r*chaos*(1-chaos),.001f,.999f);
        uint8_t in=uint8_t(std::lround((safeBipolar(input)+1)*127.5f));
        switch(p.v[33]){
        case 1:word=uint8_t((uint8_t(word<<1)|(word>>7))^in);break;
        case 2:word=uint8_t(next()>>24);break;
        case 3:word=in;break;
        default:word=uint8_t(word+1);break;
        }
    }
    static unsigned division(int index){
        constexpr unsigned values[]={0,1,3,6,12,24,48};
        return values[std::clamp(index,0,6)];
    }
};
class Coupling {
    std::array<PartSignals,couplingDelay> delay{};
    PartSignals tap{},dc{};
    unsigned cursor=0;
    std::array<Dynamics,4> dyn{};
    std::array<int,4> seeds{64,64,64,64};
    std::array<int,4> clockModes{};
    std::array<std::array<float,2>,4> depth{};
    bool transport=false;
    float clockPhase=0;
    int lanWord=-1; // -1 local, -2 selected remote unavailable
    static float source(int s,int part,const PartSignals& audio,const std::array<Dynamics,4>& d,float clock){
        if(s>=1&&s<=4)return audio[s-1];
        if(s==5)return 2*d[part].chaos-1;
        if(s==6)return d[part].held;
        if(s==7)return sn(clock);
        if(s>=8&&s<=11)return d[s-8].word/127.5f-1;
        return 0;
    }
    float inputFor(const Program& p,int part)const{
        return p.v[35]<4?tap[p.v[35]]:dyn[part].held;
    }
public:
    Coupling(){reset();}
    void clearFeedback(){delay={};tap={};dc={};cursor=0;depth={};}
    void resumeTransport(bool running){transport=running;}
    void setLanWord(int word){lanWord=word>=-2&&word<=255?word:-2;}
    void reset(){
        clearFeedback();transport=false;clockPhase=0;clockModes={};
        for(int i=0;i<4;i++)dyn[i].reset(seeds[i],i);
    }
    void seed(int part,int s){
        if(seeds[part]!=s){seeds[part]=s;dyn[part].reset(s,part);}
    }
    template<class Parts> void midi(int status,const Parts& p){
        if(status==0xfa){
            reset();transport=true;
        }else if(status==0xfb){transport=true;}
        else if(status==0xfc){transport=false;}
        else if(status==0xf8&&transport){
            for(int i=0;i<4;i++){
                auto &pr=p[i].program;
                unsigned div=Dynamics::division(pr.v[32]);
                if(clockModes[i]!=pr.v[32]){dyn[i].ticks=0;clockModes[i]=pr.v[32];}
                if(div && ++dyn[i].ticks>=div){dyn[i].ticks=0;dyn[i].step(pr,inputFor(pr,i));}
            }
        }
    }
    template<class Parts> std::array<Modulation,4> begin(const Parts& p,float rate,float slew,float externalPhase,bool clockActive){
        tap=delay[cursor];
        // All sources use a common snapshot: no voice/part traversal dependency.
        for(int i=0;i<4;i++){
            auto &pr=p[i].program;
            if(clockModes[i]!=pr.v[32]){dyn[i].ticks=0;clockModes[i]=pr.v[32];}
            if(pr.v[32]==0){
                float speedControl=pr.v[31]/127.f;
                float speed=.25f+31.75f*(speedControl*speedControl);
                dyn[i].phase+=speed/rate;
                if(dyn[i].phase>=1){dyn[i].phase-=1;dyn[i].step(pr,inputFor(pr,i));}
            }
        }
        clockPhase=clockActive?externalPhase:0;
        std::array<Modulation,4> out{};
        for(int i=0;i<4;i++)for(int r=0;r<2;r++){
            int k=25+3*r,s=p[i].program.v[k],dest=p[i].program.v[k+1];
            float target=s&&dest?bipolar(p[i].program.v[k+2]):0;
            depth[i][r]+=(target-depth[i][r])*slew;
            if(!s||!dest)continue;
            float value=s==11&&lanWord!=-1?(lanWord>=0?lanWord/127.5f-1.f:0.f):source(s,i,tap,dyn,clockPhase);
            out[i][dest-1]+=depth[i][r]*value;
        }
        for(auto &row:out)for(auto &x:row)x=safeBipolar(x);
        return out;
    }
    void end(const PartSignals& sum,float dcCoef){
        // Tap after note envelope/level; saturate and remove DC before delay.
        for(int i=0;i<4;i++){
            float x=sum[i]==0.f||!std::isfinite(sum[i])?0.f:std::tanh(2.f*sum[i]);
            float y=x-dc[i];dc[i]+=dcCoef*y;
            delay[cursor][i]=safeBipolar(y);
        }
        cursor=(cursor+1)%couplingDelay;
    }
    uint8_t word(int part)const{return dyn[part].word;}
    float delayed(int part)const{return tap[part];}
    float externalSource(int sourceId)const{return safeBipolar(source(sourceId,0,tap,dyn,clockPhase));}
};
struct Lattice {
    std::array<float,3> real{},imag{};
    float previous=0,other=.25f;
    // Three damped complex resonators with bounded nearest-neighbour coupling.
    float step(float phase,float inc,float coupling,float decay,float excite){
        float impulse=phase<previous?excite:0;previous=phase;
        auto old=real;
        const float ratios[]={1.f,1.41421356f,2.71f};
        float damp=.985f+.0148f*decay;
        float mix=.12f*coupling;
        for(int i=0;i<3;i++){
            float turn=std::min(.45f,inc*ratios[i]);
            float c=sn(turn+.25f),s=sn(turn);
            float a=real[i],b=imag[i];
            float next=damp*(c*a-s*b)+impulse*(.22f-.045f*i)+mix*(old[(i+1)%3]-a);
            real[i]=safeBipolar(next);imag[i]=safeBipolar(damp*(s*a+c*b));
        }
        return (real[0]+real[1]+real[2])/3;
    }
    float oscillator(float phase,float inc,float x,float z,float w){
        // Local bidirectional phase interaction; cross-part routes can also
        // modulate phase. Negative instantaneous increments are legal.
        other=frac(other+inc*(.5f+2*z)+inc*.8f*x*sn(phase-other));
        return sn(phase+w*.25f*sn(other-phase));
    }
};
}
