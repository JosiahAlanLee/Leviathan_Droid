#pragma once
#include "program.hpp"
#include "neural_weights.hpp"
namespace ld {
constexpr int neuralHidden=16,neuralOutputs=16,neuralWeights=352,neuralInterval=32;
using Weights=std::array<float,neuralWeights>;
using Spectrum=std::array<float,neuralOutputs>;
inline bool validWeights(const Weights& w){
    for(float v:w)if(!std::isfinite(v)||std::abs(v)>8.f)return false;
    return true;
}
class SpectralDecoder {
    Weights weights=factoryWeights;
public:
    explicit SpectralDecoder(const Weights* custom=nullptr){if(custom&&validWeights(*custom))weights=*custom;}
    Spectrum decode(const std::array<float,4>& latent)const{
        std::array<float,16> hidden{};
        for(int h=0;h<16;h++){
            float sum=weights[64+h];
            for(int i=0;i<4;i++)sum+=weights[4*h+i]*(2*unit(latent[i])-1);
            hidden[h]=std::tanh(sum);
        }
        Spectrum result{};
        float norm=0;
        for(int k=0;k<16;k++){
            float sum=weights[336+k];
            for(int h=0;h<16;h++)sum+=weights[80+k*16+h]*hidden[h];
            result[k]=std::clamp(sum,-1.f,1.f);norm+=std::abs(result[k]);
        }
        // Conservative amplitude ceiling regardless of phase alignment.
        if(norm>.85f)for(auto &v:result)v*=.85f/norm;
        return result;
    }
};
struct NeuralState {
    Spectrum value{},increment{};
    float mix=0,mixStep=0;
    int remaining=0;
    bool active=false;
    void target(const Spectrum& next,float wet){
        for(int k=0;k<16;k++)increment[k]=(next[k]-value[k])/neuralInterval;
        mixStep=(wet-mix)/neuralInterval;remaining=neuralInterval;active=true;
    }
    void advance(){
        if(remaining>0){for(int k=0;k<16;k++)value[k]+=increment[k];mix+=mixStep;--remaining;}
    }
    float sample(float phase,float inc)const{
        const float sine=sn(phase),cosine=sn(phase+.25f);
        if(!active||mix<=0)return .65f*sine;
        float s=sine,c=cosine,y=0;
        for(int h=1;h<=8;h++){
            // Smoothly remove partials between 0.40 and 0.48 cycles/sample.
            float gain=unit((.48f-inc*h)/.08f);
            if(gain<=0)break;
            y+=gain*(value[2*(h-1)]*s+value[2*(h-1)+1]*c);
            float nextS=s*cosine+c*sine;c=c*cosine-s*sine;s=nextS;
        }
        return blend(.65f*sine,y,unit(mix));
    }
};
}
