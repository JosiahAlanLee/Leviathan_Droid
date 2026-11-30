#pragma once
#include "program.hpp"
namespace ld {
// Teacher-forced fit to a synthetic coupled nonlinear control trajectory.
// 2048 train / 512 holdout, deterministic seed 0x78c51a12, 75 SGD epochs.
// One-step held-out MSE 0.13506206 -> 0.00023291.
// Not trained on recorded audio or real modulation data.
inline constexpr std::array<float,36> recurrentWeights{
0.787264709f, 0.133603182f, -0.060126007f, -0.050558274f, 0.203392357f, -0.000405680f, 0.163891972f, -0.002318107f,
-0.035600066f, 0.755073210f, 0.102423709f, -0.024175941f, -0.004563450f, 0.211239341f, 0.008885825f, 0.156287845f,
-0.062636691f, -0.078191572f, 0.787358224f, 0.154906766f, 0.163423626f, 0.000930581f, 0.206735997f, -0.002203999f,
0.128008382f, -0.025377520f, -0.052821089f, 0.757949653f, 0.005960187f, 0.165321535f, -0.001310390f, 0.214626796f,
-0.000132520f, 0.001902882f, -0.003748973f, -0.000378671f 
};
struct RecurrentState {
    std::array<float,4> state{};
    double elapsed=0;
    void reset(){*this=RecurrentState{};}
    void step(const std::array<float,4>& latent){
        std::array<float,4> next{};
        for(int i=0;i<4;i++){
            float x=recurrentWeights[32+i];
            for(int j=0;j<4;j++){
                x+=recurrentWeights[8*i+j]*state[j];
                x+=recurrentWeights[8*i+4+j]*(2*unit(latent[j])-1);
            }
            next[i]=std::isfinite(x)?std::tanh(x):0.f;
        }
        state=next;
    }
    std::array<float,4> advance(const std::array<float,4>& latent,double seconds,float mix){
        // Fixed 100 Hz recurrent control rate, independent of callback boundaries.
        elapsed+=seconds;
        while(elapsed>=.01){elapsed-=.01;step(latent);}
        std::array<float,4> out{};
        for(int j=0;j<4;j++)out[j]=unit(blend(latent[j],.5f+.5f*state[j],unit(mix)));
        return out;
    }
};
}
