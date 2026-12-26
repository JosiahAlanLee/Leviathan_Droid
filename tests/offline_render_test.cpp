#include "../app/src/main/cpp/offline.hpp"
#include <cassert>
#include <cstdint>
#include <iostream>
#include <string>
#include <vector>

namespace {
void be16(std::vector<uint8_t>& out, uint16_t value) {
    out.push_back(uint8_t(value>>8)); out.push_back(uint8_t(value));
}
void be32(std::vector<uint8_t>& out, uint32_t value) {
    out.push_back(uint8_t(value>>24)); out.push_back(uint8_t(value>>16));
    out.push_back(uint8_t(value>>8)); out.push_back(uint8_t(value));
}
void le32(std::vector<uint8_t>& out, uint32_t value) {
    out.push_back(uint8_t(value)); out.push_back(uint8_t(value>>8));
    out.push_back(uint8_t(value>>16)); out.push_back(uint8_t(value>>24));
}
void tag(std::vector<uint8_t>& out, const char* value) {
    for(int i=0;i<4;i++) out.push_back(uint8_t(value[i]));
}
void delta(std::vector<uint8_t>& out, uint32_t value) {
    uint8_t bytes[4];
    int count=0;
    do {
        bytes[count++]=uint8_t(value&0x7f);
        value>>=7;
    } while(value);
    for(int i=count-1;i>=0;i--)
        out.push_back(uint8_t(bytes[i]|(i?0x80:0)));
}
uint32_t leAt(const std::vector<uint8_t>& in, size_t at) {
    return uint32_t(in[at])|(uint32_t(in[at+1])<<8)|
        (uint32_t(in[at+2])<<16)|(uint32_t(in[at+3])<<24);
}

std::vector<uint8_t> performanceBytes(const ld::Performance& performance) {
    std::vector<uint8_t> out={'L','D','P','1',8,48};
    for(const auto& part:performance) for(const int value:part)
        out.push_back(uint8_t(value));
    le32(out,ld::performanceCrc(out.data(),out.size()));
    return out;
}

std::vector<uint8_t> midiBytes(uint32_t tempo=500000, uint64_t onset=0) {
    std::vector<uint8_t> track;
    delta(track,0); track.insert(track.end(),{0xff,0x51,0x03,
        uint8_t(tempo>>16),uint8_t(tempo>>8),uint8_t(tempo)});
    delta(track,0); track.insert(track.end(),{0xc0,1});
    delta(track,0); track.insert(track.end(),{0xb0,16,90});
    delta(track,uint32_t(onset)); track.insert(track.end(),{0x90,60,100});
    // Note-off zero uses running status from the preceding Note On.
    delta(track,480); track.insert(track.end(),{60,0});
    delta(track,0); track.insert(track.end(),{0xff,0x2f,0x00});
    std::vector<uint8_t> out;
    tag(out,"MThd"); be32(out,6); be16(out,0); be16(out,1); be16(out,480);
    tag(out,"MTrk"); be32(out,uint32_t(track.size()));
    out.insert(out.end(),track.begin(),track.end());
    return out;
}

double energy(const std::vector<int16_t>& pcm, size_t firstFrame, size_t lastFrame) {
    double result=0;
    lastFrame=std::min(lastFrame,pcm.size()/2);
    for(size_t i=firstFrame*2;i<lastFrame*2;i++) {
        const double sample=pcm[i]/32768.0;
        result+=sample*sample;
    }
    return result;
}
}

int main() {
    const auto* crcInput=reinterpret_cast<const uint8_t*>("123456789");
    assert(ld::performanceCrc(crcInput,9)==0xcbf43926u);

    ld::Performance performance;
    for(int ch=0;ch<4;ch++) {
        performance[ch]=ld::Program{}.v;
        performance[ch][0]=ch;
    }
    performance[0][1]=90;
    performance[1][4]=100;
    const auto rawPerformance=performanceBytes(performance);
    ld::Performance decoded;
    std::string error;
    assert(ld::decodePerformance(rawPerformance,decoded,error));
    assert(decoded==performance);
    auto corrupt=rawPerformance;
    corrupt[9]^=1;
    assert(!ld::decodePerformance(corrupt,decoded,error));
    auto hybrid=rawPerformance;
    hybrid[4]=7;
    assert(!ld::decodePerformance(hybrid,decoded,error));

    ld::Score score;
    assert(ld::decodeScore(midiBytes(),score,error));
    assert(score.division==480 && score.events.size()==4 && score.tempos.size()==1);
    std::vector<int16_t> pcm, second;
    assert(ld::renderScore(performance,score,48000,.25,pcm,error));
    assert(pcm.size()==36001*2);
    assert(energy(pcm,0,pcm.size()/2)>.01);
    assert(ld::renderScore(performance,score,48000,.25,second,error));
    assert(pcm==second);

    std::vector<uint8_t> wav;
    assert(ld::encodeWav(pcm,48000,wav,error));
    assert(wav.size()==44+pcm.size()*2);
    assert(std::string(wav.begin(),wav.begin()+4)=="RIFF");
    assert(std::string(wav.begin()+8,wav.begin()+12)=="WAVE");
    assert(leAt(wav,4)==wav.size()-8);
    assert(leAt(wav,24)==48000);
    assert(leAt(wav,40)==pcm.size()*2);

    // At 120 BPM and PPQN 480, tick 2 is exactly frame 100 at 48 kHz.
    // This onset is not aligned to the renderer's 256-frame maximum block.
    ld::Score precise;
    assert(ld::decodeScore(midiBytes(500000,2),precise,error));
    std::vector<int16_t> precisePcm;
    assert(ld::renderScore(performance,precise,48000,0,precisePcm,error));
    assert(energy(precisePcm,0,100)==0);
    assert(energy(precisePcm,100,200)>0);

    ld::Score faster;
    assert(ld::decodeScore(midiBytes(250000),faster,error));
    std::vector<int16_t> fastPcm;
    assert(ld::renderScore(performance,faster,48000,0,fastPcm,error));
    assert(fastPcm.size()==12001*2);
    assert(!ld::renderScore(performance,score,48000,121,fastPcm,error));
    ld::Score invalidDivision;
    invalidDivision.division=0;
    assert(!ld::renderScore(performance,invalidDivision,48000,0,fastPcm,error));

    auto smpte=midiBytes();
    smpte[12]=0x80;
    assert(!ld::decodeScore(smpte,score,error));
    auto truncated=midiBytes();
    truncated.pop_back();
    assert(!ld::decodeScore(truncated,score,error));
    std::vector<int16_t> odd(1);
    assert(!ld::encodeWav(odd,48000,wav,error));
    std::cout<<"Offline performance/MIDI renderer tests passed\n";
}
