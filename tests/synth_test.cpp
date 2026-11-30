#include "../app/src/main/cpp/synth.hpp"
#include <cassert>
#include <iostream>
#include <vector>
int main(){
    for(int rate:{44100,48000,96000}){
        ld::Synth s(rate);
        std::vector<float> b(512);
        auto energy=[&](){double e=0;for(float x:b){assert(std::isfinite(x));assert(std::abs(x)<=.80001f);e+=x*x;}return e;};
        s.render(b.data(),256);assert(energy()==0);
        for(int ch=0;ch<4;ch++){
            s.event({0x90|ch,60,110});s.render(b.data(),256);assert(energy()>.0001);
            s.event({0xb0|ch,16,127});s.event({0xb0|ch,17,127});
            s.render(b.data(),256);assert(energy()>.0001);
            s.event({0x90|ch,60,0});
            for(int i=0;i<400;i++)s.render(b.data(),256);
            assert(energy()==0);
        }
        for(int ch=0;ch<4;ch++)for(int n=0;n<12;n++)s.event({0x90|ch,36+n,127});
        s.render(b.data(),256);assert(energy()>.0001);
        s.event({0xfc,0,0});s.render(b.data(),256);assert(energy()==0);
        s.event({0x94,60,127});s.render(b.data(),256);assert(energy()==0);
    }
    std::cout<<"DSP smoke tests passed\n";
}
