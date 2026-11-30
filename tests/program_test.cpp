#include "../app/src/main/cpp/synth.hpp"
#include <cassert>
#include <iostream>
#include <vector>
double energy(const std::vector<float>& b){double e=0;for(float x:b){assert(std::isfinite(x));assert(std::abs(x)<=.80001f);e+=x*x;}return e;}
int main(){
    ld::Program p;
    auto a=p.target();assert(std::abs(a[0]-32.f/127)<1e-6);assert(std::abs(a[1]-45.f/127)<1e-6);
    p.set(13,3);p.set(14,127);p.set(15,0);p.set(7,0);p.set(1,127);
    assert(p.target()[2]==0);p.set(1,0);assert(p.target()[2]==1);
    p.set(16,3);p.set(17,127);p.set(18,127);assert(p.target()[2]==1);
    p.set(13,99);assert(p.v[13]==4);p.set(12,99);assert(p.v[12]==8);
    ld::UserFrames user{};
    for(int f=0;f<16;f++)for(int i=0;i<128;i++)user[f*128+i]=int16_t(24000*std::sin(ld::twopi*i/128.f));
    ld::WaveRom rom(&user);
    assert(std::abs(rom.read(8,0,.25f,.001f))>.6f);
    assert(std::abs(rom.read(8,0,.999999f,.001f)-rom.read(8,0,0,.001f))<.001f);
    assert(std::abs(rom.read(0,.5f,.25f,.001f)-.5f*(rom.read(0,7.f/15,.25f,.001f)+rom.read(0,8.f/15,.25f,.001f)))<1e-5);
    for(int rate:{44100,48000,96000}){
        ld::Synth s(rate,&user);std::vector<float> b(512);
        for(int engine=0;engine<7;engine++){
            s.panic();s.event({0xc0,engine,0});
            s.event({0x100,12,8});s.event({0x90,57,100});s.render(b.data(),256);assert(energy(b)>.000001);
        }
        s.panic();s.event({0xc0,6,0});
        for(int source=0;source<4;source++)for(int shape=0;shape<4;shape++)for(int filter=0;filter<4;filter++){
            s.panic();s.event({0x100,9,source});s.event({0x100,10,shape});s.event({0x100,11,filter});
            s.event({0x100,12,0});s.event({0xb0,16,70});s.event({0xb0,17,100});
            s.event({0x90,55,100});for(int i=0;i<8;i++)s.render(b.data(),256);
            assert(energy(b)>.0000001);
        }
        for(int i=0;i<40;i++)s.event({0x90,40+i,127});
        s.render(b.data(),256);assert(energy(b)>0);
        s.panic();s.render(b.data(),256);assert(energy(b)==0);
    }
    std::cout<<"Programmable DSP tests passed\n";
}
