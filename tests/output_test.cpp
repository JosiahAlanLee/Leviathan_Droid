#include "../app/src/main/cpp/output.hpp"
#include <cassert>
#include <iostream>
#include <limits>
#include <vector>
using namespace ld;
int main(){
    assert(pcm16(0)==0&&pcm16(1)==32767&&pcm16(-1)==-32768);
    assert(pcm16(2)==32767&&pcm16(-2)==-32768);
    assert(pcm16(std::numeric_limits<float>::quiet_NaN())==0);
    assert(pcm16(std::numeric_limits<float>::infinity())==0);
    float src[]={.5f,-.5f,0.f,1.f};int16_t dest[4]{};
    convertPcm16(src,dest,4);assert(dest[0]==16384&&dest[1]==-16384&&dest[2]==0&&dest[3]==32767);
    for(int rate:{44100,48000})for(int mode=1;mode<=3;mode++){
        ReferenceTone a,b;a.start(mode,rate);b.start(mode,rate);
        const int frames=rate*3+128;
        std::vector<float> x(frames*2),y(frames*2);
        a.render(x.data(),frames);
        for(int offset=0;offset<frames;){int n=std::min(73,frames-offset);b.render(y.data()+offset*2,n);offset+=n;}
        assert(x==y&&!a.active()&&!b.active());
        double e=0;int crossings=0;float prior=0;
        for(int i=0;i<frames;i++){
            float l=x[2*i],r=x[2*i+1];assert(std::abs(l)<=.063096f&&std::abs(r)<=.063096f);
            if(mode==2)assert(r==0);
            if(mode==3)assert(l==0);
            if(mode==1)assert(l==r);
            float v=mode==3?r:l;e+=v*v;
            if(i>=rate&&i<2*rate&&prior<=0&&v>0)++crossings;
            prior=v;
            if(i>=3*rate)assert(l==0&&r==0);
        }
        assert(e>1&&crossings>=439&&crossings<=441);
        assert(x[0]==0&&x[1]==0&&x[(3*rate-1)*2]==0&&x[(3*rate-1)*2+1]==0);
    }
    std::cout<<"PCM16 conversion, reference channels/rate, duration and partition tests passed\n";
}
