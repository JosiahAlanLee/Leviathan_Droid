#include "../app/src/main/cpp/synth.hpp"
#include "../app/src/main/cpp/output.hpp"
#include <cassert>
#include <cmath>
#include <memory>
#include <iostream>
#include <vector>
int main(){
    for(int p=0;p<=100;p++){
        auto g=ld::stereoGains(p),h=ld::stereoGains(100-p);
        assert(std::abs(g.left*g.left+g.right*g.right-.5f)<1e-6f);
        assert(g.left==h.right&&g.right==h.left);
    }
    assert(ld::packStereo(50,50,50,50,false)==ld::centeredStereo);
    assert(ld::stereoGains(50).left==.5f&&ld::stereoGains(50).right==.5f);
    std::vector<float> buf(2048*2);
    for(int rate:{44100,48000})for(int p=0;p<4;p++)for(int engine=0;engine<7;engine++){
        auto s=std::make_unique<ld::Synth>(rate);
        s->event({0xc0|p,engine,0});s->event({0x90|p,60,100});
        s->render(buf.data(),2048);
        double energy=0;
        for(size_t i=0;i<buf.size();i+=2){assert(buf[i]==buf[i+1]);energy+=buf[i]*buf[i];}
        assert(energy>0);
        s->setStereo(ld::packStereo(0,0,0,0,false));s->render(buf.data(),2048);
        energy=0;for(size_t i=0;i<buf.size();i+=2){assert(buf[i+1]==0);energy+=buf[i]*buf[i];}assert(energy>0);
        s->setStereo(ld::packStereo(100,100,100,100,false));s->render(buf.data(),2048);
        energy=0;for(size_t i=0;i<buf.size();i+=2){assert(buf[i]==0);energy+=buf[i+1]*buf[i+1];}assert(energy>0);
        s->setStereo(ld::packStereo(0,25,75,100,true));s->render(buf.data(),2048);
        energy=0;for(size_t i=0;i<buf.size();i+=2){assert(buf[i]==buf[i+1]);energy+=buf[i]*buf[i];}assert(energy>0);
    }
    auto s=std::make_unique<ld::Synth>(48000);
    for(int p=0;p<4;p++)s->event({0x90|p,60+p,100});
    s->render(buf.data(),2048);
    std::vector<int16_t> pcm(buf.size());ld::convertPcm16(buf.data(),pcm.data(),int(pcm.size()));
    for(size_t i=0;i<buf.size();i+=2){assert(buf[i]==buf[i+1]);assert(pcm[i]==pcm[i+1]);}
    std::cout<<"Centered stereo, explicit pan, mono monitor and PCM symmetry passed\n";
}
