#include "../app/src/main/cpp/offline.hpp"
#include <cerrno>
#include <cstdlib>
#include <fstream>
#include <iostream>
#include <string>
#include <vector>

namespace {
constexpr size_t MAX_PERFORMANCE_BYTES=186;
constexpr size_t MAX_MIDI_BYTES=16*1024*1024;

void usage() {
    std::cerr<<"usage: render_performance PERFORMANCE.ldp INPUT.mid OUTPUT.wav "
               "[--rate 8000..192000] [--tail 0..120]\n";
}

bool readFile(const std::string& path, size_t maximum,
              std::vector<uint8_t>& out, std::string& error) {
    std::ifstream input(path,std::ios::binary|std::ios::ate);
    if(!input) { error="cannot open "+path; return false; }
    const std::streamoff length=input.tellg();
    if(length<0 || uint64_t(length)>maximum) {
        error="input is too large: "+path;
        return false;
    }
    out.resize(size_t(length));
    input.seekg(0);
    if(length>0 && !input.read(reinterpret_cast<char*>(out.data()),length)) {
        error="cannot read "+path;
        return false;
    }
    return true;
}

bool parseRate(const char* text, int& rate) {
    errno=0;
    char* end=nullptr;
    const long value=std::strtol(text,&end,10);
    if(errno || end==text || *end || value<8000 || value>192000) return false;
    rate=int(value);
    return true;
}

bool parseTail(const char* text, double& tail) {
    errno=0;
    char* end=nullptr;
    const double value=std::strtod(text,&end);
    if(errno || end==text || *end || !std::isfinite(value) || value<0 || value>120)
        return false;
    tail=value;
    return true;
}
}

int main(int argc, char** argv) {
    if(argc<4) { usage(); return 2; }
    const std::string performancePath=argv[1], midiPath=argv[2], wavPath=argv[3];
    if(wavPath==performancePath || wavPath==midiPath) {
        std::cerr<<"output must differ from both inputs\n";
        return 2;
    }
    int rate=48000;
    double tail=2.0;
    for(int i=4;i<argc;i++) {
        const std::string option=argv[i];
        if(i+1>=argc) { usage(); return 2; }
        if(option=="--rate") {
            if(!parseRate(argv[++i],rate)) { usage(); return 2; }
        } else if(option=="--tail") {
            if(!parseTail(argv[++i],tail)) { usage(); return 2; }
        } else {
            usage();
            return 2;
        }
    }
    std::vector<uint8_t> performanceBytes, midiBytes, wav;
    ld::Performance performance;
    ld::Score score;
    std::vector<int16_t> pcm;
    std::string error;
    if(!readFile(performancePath,MAX_PERFORMANCE_BYTES,performanceBytes,error) ||
       !ld::decodePerformance(performanceBytes,performance,error) ||
       !readFile(midiPath,MAX_MIDI_BYTES,midiBytes,error) ||
       !ld::decodeScore(midiBytes,score,error) ||
       !ld::renderScore(performance,score,rate,tail,pcm,error) ||
       !ld::encodeWav(pcm,rate,wav,error)) {
        std::cerr<<"render_performance: "<<error<<'\n';
        return 1;
    }
    std::ofstream output(wavPath,std::ios::binary|std::ios::trunc);
    if(!output || !output.write(reinterpret_cast<const char*>(wav.data()),std::streamsize(wav.size()))) {
        std::cerr<<"render_performance: cannot write "<<wavPath<<'\n';
        return 1;
    }
    std::cout<<"Wrote "<<pcm.size()/2<<" stereo frames at "<<rate<<" Hz to "
             <<wavPath<<'\n';
    return 0;
}
