#include "../app/src/main/cpp/synth.hpp"
#include <cassert>
#include <iostream>
#include <memory>
#include <vector>
int main(){
    ld::SpectralDecoder dec;
    auto a=dec.decode({.1f,.3f,.5f,.7f}),b=dec.decode({.9f,.3f,.5f,.7f});
    float norm=0,diff=0;for(int i=0;i<16;i++){norm+=std::abs(a[i]);diff+=std::abs(a[i]-b[i]);}
    assert(norm<=.85001f&&diff>.02f);
    ld::Weights bad{};bad[0]=NAN;
    assert(!ld::validWeights(bad));ld::SpectralDecoder rejected(&bad);
    assert(rejected.decode({.1f,.3f,.5f,.7f})==a);
    ld::Weights custom{};custom[336]=.5f;ld::SpectralDecoder fixture(&custom);
    auto expected=fixture.decode({.1f,.3f,.5f,.7f});assert(expected[0]==.5f&&expected[1]==0);
    ld::NeuralState state;state.target(expected,1);
    for(int i=0;i<32;i++)state.advance();
    assert(std::abs(state.sample(.25f,.001f)-.5f)<1e-6);
    state.target({},0);for(int i=0;i<32;i++)state.advance();assert(std::abs(state.sample(.25f,.001f)-.65f)<1e-6);
    for(int rate:{44100,48000,96000}){
        auto x=std::make_unique<ld::Synth>(rate),y=std::make_unique<ld::Synth>(rate);
        for(auto* s:{x.get(),y.get()})for(int c=0;c<4;c++){
            s->event({0xc0|c,6,0});s->event({0x100|c,9,6});s->event({0x100|c,36,127});
            s->event({0x100|c,25,1+(c+3)%4});s->event({0x100|c,26,1});s->event({0x100|c,27,100});
            for(int n=0;n<8;n++)s->event({0x90|c,40+c*8+n,100});
        }
        std::vector<float> p(8192),q(8192);x->render(p.data(),4096);
        for(int i=0;i<4096;){int n=std::min(29,4096-i);y->render(q.data()+i*2,n);i+=n;}
        double energy=0;for(size_t i=0;i<p.size();i++){assert(std::isfinite(p[i]));assert(std::abs(p[i])<=.80001f);assert(std::abs(p[i]-q[i])<1e-6f);energy+=p[i]*p[i];}assert(energy>.0001);
        for(int k=0;k<16;k++){x->render(p.data(),4096);for(float v:p)assert(std::isfinite(v)&&std::abs(v)<=.80001f);}
        x->panic();x->render(p.data(),4096);for(float v:p)assert(v==0);
    }
    std::cout<<"Neural spectrum, validation, fallback and partition tests passed\n";
}
