#pragma once
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
namespace ld {
constexpr int engineCount=7, parameterCount=48;
constexpr float pi=3.14159265358979323846f, twopi=2*pi;
inline float unit(float x){return std::clamp(x,0.f,1.f);}
inline float frac(float x){return x-std::floor(x);}
inline float blend(float a,float b,float t){return a+(b-a)*t;}
inline float sn(float p){return std::sin(twopi*p);}
struct Program {
    // Engine, macros A/B, sync, level, X/Y/Z/W bases, source/shaper/filter/table,
    // then four routes, each destination/start/end. Two routes per macro.
    // The last four are the envelope: attack, decay, sustain, release.
    std::array<int,parameterCount> v{0,32,45,0,89,0,0,64,64,0,0,0,0,
        1,0,127,0,0,0,2,0,127,0,0,0,
        0,0,64,0,0,64,48,0,0,64,4,127,2,0,4,64,0,4,96,
        32,64,127,64};
    static int maximum(int k){
        if(k==0)return engineCount-1;
        if(k==9)return 9;
        if(k==10||k==11)return 3;
        if(k==12)return 8;
        if(k>=13&&k<25&&(k-13)%3==0)return 4;
        if(k==25||k==28)return 11;
        if(k==26||k==29||k==32)return 6;
        if(k==33)return 3;
        if(k==35||k==37||k==39||k==42)return 4;
        if(k==38)return 2;
        if(k==41)return 1;
        return 127;
    }
    void set(int k,int value){if(k>=0&&k<parameterCount)v[k]=std::clamp(value,0,maximum(k));}
    std::array<float,4> target()const{
        std::array<float,4> p{};
        for(int j=0;j<4;j++)p[j]=v[5+j]/127.f;
        for(int i=0;i<4;i++){
            int k=13+3*i,d=v[k];
            if(d>0)p[d-1]+=blend(v[k+1]/127.f,v[k+2]/127.f,v[1+i/2]/127.f);
        }
        for(auto &x:p)x=unit(x);
        return p;
    }
};
// Envelope time constants. The defaults are exactly the 4 ms attack and 85 ms
// release that every voice had before the envelope could be set.
inline float attackTime(int v){return .004f*std::pow(2.f,(v-32)/12.f);}  // 0.6 ms to 1 s
inline float decayTime(int v){return .085f*std::pow(2.f,(v-64)/14.f);}   // 3.6 ms to 1.9 s, also release
inline float sustainLevel(int v){return v*v/(127.f*127.f);}
using UserFrames=std::array<int16_t,16*128>;
// Adapted from Leviathan otis.rs Fourier ROM design (BSD-3-Clause).
// C++ reconstruction, not hardware or bit-identical Rust emulation.
class WaveRom {
    static constexpr int F=16,S=128,T=9,L=5;
    std::array<float,T*L*F*S> data{};
    float& at(int t,int l,int f,int s){return data[((t*L+l)*F+f)*S+s];}
    float at(int t,int l,int f,int s)const{return data[((t*L+l)*F+f)*S+s];}
public:
    explicit WaveRom(const UserFrames* user=nullptr){
        std::array<std::array<float,S>,17> sine{},cosine{};
        for(int h=0;h<=16;h++)for(int s=0;s<S;s++){
            sine[h][s]=sn(h*s/128.f);cosine[h][s]=sn(h*s/128.f+.25f);
        }
        for(int t=0;t<T;t++)for(int f=0;f<F;f++){
            std::array<float,17> a{},b{};
            int bank=t%4;bool warm=t>=4&&t<8;float x=f/15.f;
            for(int h=1;h<=16;h++){
                float n=float(h),w=1/(1+(n/4)*(n/4));
                if(t==8){
                    if(user)for(int s=0;s<S;s++){
                        float y=(*user)[f*S+s]/32768.f;
                        a[h]+=y*sine[h][s]*(2.f/S);b[h]+=y*cosine[h][s]*(2.f/S);
                    }
                    else if(h==1)a[h]=.5f;
                }else if(bank==0){
                    float d=.44f*(n-(2+(warm?8:12)*x));
                    a[h]=(warm?(1+w)*.5f:1.f)/(n*(1+d*d));
                }else if(bank==1){
                    float k=0;
                    switch(h){case 1:k=.45f;break;case 3:k=.35f*(1-x);break;case 5:k=.22f;break;case 8:k=.31f*x;break;case 13:k=.18f*x;break;default:break;}
                    a[h]=k*(warm?.25f*(1+3*w):1.f);
                }else if(bank==2){
                    float k=sn(h*(9+f)/128.f)/n*(warm?w*w:1.f);
                    float shift=.25f-h*(9+f)/128.f;a[h]=k*sn(shift+.25f);b[h]=k*sn(shift);
                }else{
                    float r=1+f*.375f;
                    if((f*3)%8==0){if(h==int(r))a[h]=warm?.5f:1.f;if(warm&&h==1)a[h]+=.5f;}
                    else{
                        float den=pi*(r*r-n*n);
                        a[h]=n*sn(r)/den;b[h]=r*(1-sn(r+.25f))/den;
                        if(warm){a[h]*=w*w*w;b[h]*=w*w*w;}
                    }
                    a[h]*=.67f;b[h]*=.67f;
                }
            }
            float norm=0;for(int h=1;h<=16;h++)norm+=std::hypot(a[h],b[h]);
            float scale=norm>.85f?.85f/norm:1.f;
            for(int l=0;l<L;l++)for(int s=0;s<S;s++){
                float y=0;for(int h=1;h<=(16>>l);h++)y+=a[h]*sine[h][s]+b[h]*cosine[h][s];
                at(t,l,f,s)=scale*y;
            }
        }
    }
    float read(int table,float frame,float phase,float step)const{
        table=std::clamp(table,0,T-1);
        int l=0;while(l<L-1&&step*(16>>l)>.45f)++l;
        float p=frac(phase)*S;int i=int(p)&(S-1),j=(i+1)&(S-1);
        float x=unit(frame)*(F-1);int a=int(x),b=std::min(F-1,a+1);
        auto row=[&](int r){return blend(at(table,l,r,i),at(table,l,r,j),p-std::floor(p));};
        return blend(row(a),row(b),x-a);
    }
};
inline float blep(float p,float dt){
    if(dt<=0)return 0;
    if(p<dt){float x=p/dt;return 2*x-x*x-1;}
    if(p>1-dt){float x=(p-1)/dt;return x*x+2*x+1;}
    return 0;
}
inline float saw(float p,float dt){return 2*p-1-blep(p,dt);}
struct GraphState {
    float low=0,dc=0,band=0;
    float process(float x,float aux,int shape,int filter,float drive,float g,float k,float dcCoef){
        switch(shape){
        case 1:x=sn(x*(.25f+1.75f*drive));break;
        case 2:x=blend(x,x*aux,drive);break;
        case 3:x=std::tanh(x*(1+12*drive));break;
        default:break;
        }
        float clean=x-dc;dc+=dcCoef*clean;
        float b=(band+g*(clean-low))/(1+g*(g+k));
        float l=low+g*b;band=2*b-band;low=2*l-low;
        if(!std::isfinite(band)||!std::isfinite(low)){*this=GraphState{};return 0;}
        if(std::abs(band)<1.e-20f)band=0;
        if(std::abs(low)<1.e-20f)low=0;
        switch(filter){case 1:return std::tanh(l);case 2:return std::tanh(b);case 3:return std::tanh(clean-k*b-l);default:return clean;}
    }
};
}
