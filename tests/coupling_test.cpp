#include "../app/src/main/cpp/synth.hpp"
#include <cassert>
#include <iostream>
#include <memory>
#include <vector>
using namespace ld;
void setup(Synth& s,int source){
    for(int c=0;c<4;c++){
        s.event({0xc0|c,6,0});s.event({0x100|c,9,source});
        s.event({0x100|c,25,1+(c+3)%4});s.event({0x100|c,26,5});s.event({0x100|c,27,127});
        s.event({0x100|c,28,5});s.event({0x100|c,29,1});s.event({0x100|c,30,0});
        s.event({0x100|c,31,127});s.event({0x100|c,34,12+c});
        for(int n=0;n<8;n++)s.event({0x90|c,35+5*c+n,110});
    }
}
int main(){
    std::array<Part,4> p{};Coupling c;
    p[0].program.set(25,1);p[0].program.set(26,5);p[0].program.set(27,127);
    PartSignals impulse{1,0,0,0},zero{};
    for(int n=0;n<64;n++){auto m=c.begin(p,48000,1,0,false);assert(m[0][4]==0);c.end(n==0?impulse:zero,0.001f);}
    auto m=c.begin(p,48000,1,0,false);assert(m[0][4]>.5f);c.end(zero,.001f);
    c.reset();assert(c.begin(p,48000,1,0,false)[0][4]==0);
    // External register divider, transport gating and reproducible restart.
    p[0].program.set(32,3);c.midi(0xfa,p);
    for(int n=0;n<5;n++){c.midi(0xf8,p);assert(c.word(0)==0);}
    c.midi(0xf8,p);assert(c.word(0)==1);
    c.midi(0xfc,p);for(int n=0;n<12;n++)c.midi(0xf8,p);assert(c.word(0)==1);
    c.midi(0xfb,p);for(int n=0;n<6;n++)c.midi(0xf8,p);assert(c.word(0)==2);
    c.midi(0xfa,p);assert(c.word(0)==0);
    // Exercise the complete Synth path with maximum signed depth and 32 voices.
    for(int rate:{44100,48000,96000})for(int source:{4,5}){
        auto a=std::make_unique<Synth>(rate),b=std::make_unique<Synth>(rate);
        setup(*a,source);setup(*b,source);
        std::vector<float> x(8192),y(8192);
        a->render(x.data(),4096);
        int offset=0;while(offset<4096){int n=std::min(37,4096-offset);b->render(y.data()+offset*2,n);offset+=n;}
        double energy=0;
        for(size_t i=0;i<x.size();i++){
            assert(std::isfinite(x[i]));assert(std::abs(x[i])<=.80001f);
            assert(std::abs(x[i]-y[i])<1.e-6f);energy+=x[i]*x[i];
        }
        assert(energy>.0001);
        for(int j=0;j<64;j++){a->render(x.data(),4096);for(float v:x){assert(std::isfinite(v));assert(std::abs(v)<=.80001f);}}
        a->panic();a->render(x.data(),4096);for(float v:x)assert(v==0);
    }
    // Verify feedback is audible rather than merely a metadata change.
    auto a=std::make_unique<Synth>(),b=std::make_unique<Synth>();
    setup(*a,5);setup(*b,5);
    for(int i=0;i<4;i++){b->event({0x100|i,25,0});b->event({0x100|i,28,0});}
    std::vector<float> x(8192),y(8192);a->render(x.data(),4096);b->render(y.data(),4096);
    double delta=0;for(size_t i=0;i<x.size();i++)delta+=std::abs(x[i]-y[i]);assert(delta>1);
    std::cout<<"Coupling, transport and partition invariance tests passed\n";
}
