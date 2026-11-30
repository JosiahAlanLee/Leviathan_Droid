#include "../app/src/main/cpp/synth.hpp"
#include <cassert>
#include <cmath>
#include <iostream>
#include <memory>
#include <vector>
using namespace ld;
double energy(const std::vector<float>& b){
    double e=0;for(float x:b){assert(std::isfinite(x)&&std::abs(x)<=.80001f);e+=x*x;}return e;
}
void event(Synth& s,int part,int parameter,int value){s.event({0x100|part,parameter,value});}
void prepare(Synth& s,int source){
    event(s,0,38,1);
    s.event({0x90,48,100});
    std::vector<float> capture(8192);
    for(int i=0;i<4;i++)s.render(capture.data(),4096);
    assert(s.memoryCount(0)==16384);
    event(s,0,38,0);s.panic();
    s.event({0xc1,6,0});event(s,1,9,source);event(s,1,39,0);
    s.event({0x91,60,100});
}
int main(){
    AudioMemory mem(8000);
    assert(mem.capacity()==16000&&mem.count()==0&&mem.read(0)==0);
    for(int i=0;i<20000;i++)mem.capture(.5f*sn(i/128.f),1,1,0);
    assert(mem.count()==16000&&mem.begin()==4000&&mem.end()==20000);
    assert(mem.read(3999)==0&&mem.read(20000)==0);
    assert(std::abs(mem.read(4000.5)-.5f*(mem.read(4000)+mem.read(4001)))<1e-6);
    auto frozen=mem.end();mem.capture(1,0,0,0);assert(mem.end()==frozen);
    ImprintAnalyzer analyzer;
    auto coeff=analyzer.analyze(mem,.5f,.5f);
    float norm=0;for(float x:coeff){assert(std::isfinite(x));norm+=std::abs(x);}
    assert(norm>.01f&&norm<=.85001f);
    GranularVoice g;g.seed(27);
    double e=0;for(int i=0;i<8000;i++){float x=g.sample(mem,0,8000,1,.5f,.5f,.5f,.9f,true);assert(std::isfinite(x)&&std::abs(x)<=1);e+=x*x;}
    assert(e>1);
    unsigned ver=mem.version();mem.clear();assert(mem.version()!=ver&&mem.count()==0);
    assert(g.sample(mem,0,8000,1,.5f,.5f,.5f,.9f,false)==0);
    for(int i=0;i<16000;i++)mem.capture(0,2,1,0);
    assert(mem.read(double(mem.begin()))==0); // stale cells cannot reappear after clear
    for(int i=0;i<32000;i++){mem.capture(1000,2,1,0);assert(std::abs(mem.read(double(mem.end()-1)))<=1);}
    for(int rate:{44100,48000,96000})for(int source:{7,8}){
        auto a=std::make_unique<Synth>(rate),b=std::make_unique<Synth>(rate);
        std::vector<float> x(8192),y(8192);
        a->event({0xc1,6,0});event(*a,1,9,source);event(*a,1,39,0);a->event({0x91,60,127});a->render(x.data(),4096);assert(energy(x)==0);
        // Fresh instances ensure identical seed and control-frame history.
        a=std::make_unique<Synth>(rate);prepare(*a,source);prepare(*b,source);
        a->render(x.data(),4096);
        for(int pos=0;pos<4096;){int n=std::min(37,4096-pos);b->render(y.data()+pos*2,n);pos+=n;}
        assert(energy(x)>.001);
        for(size_t i=0;i<x.size();i++)assert(std::abs(x[i]-y[i])<1e-6f);
        // Record reader output into its own source bank: bounded recursion.
        event(*a,0,38,2);event(*a,0,42,1);event(*a,0,40,127);
        for(int j=0;j<64;j++){a->render(x.data(),4096);energy(x);}
        a->panic();a->render(x.data(),4096);assert(energy(x)==0);
        event(*a,0,38,0);a->event({0x110,0,0});assert(a->memoryCount(0)==0);
    }
    std::cout<<"Audio memory, granular, imprint and recursive stress tests passed\n";
}
