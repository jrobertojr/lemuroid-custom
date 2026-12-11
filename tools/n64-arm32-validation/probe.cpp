// Original isolated Libretro GLES3 diagnostic frontend. CC0.
// Reads only explicit fixture/core arguments; all writes use its temporary dir.
#include <libretro.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <dlfcn.h>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cstdint>
#include <ctime>
#include <algorithm>
#include <map>
#include <string>
#include <vector>

static const char* directory;
static const char* cpu;
static bool baseline;
static std::map<std::string,std::string> options;
static retro_hw_render_callback hw{};
static EGLDisplay display;
static EGLConfig config;
static EGLContext context;
static EGLSurface surface;
static GLuint fbo, texture, depth;
static uint64_t videos, audio_frames, audio_nonzero, polls, inputs[4];
static uint64_t colored_samples, recreated_colored_samples;
static bool recreated;
static uint64_t now_ns(){timespec t{};clock_gettime(CLOCK_MONOTONIC,&t);return uint64_t(t.tv_sec)*1000000000+t.tv_nsec;}
static void logmessage(enum retro_log_level, const char* fmt, ...) {
    va_list ap; va_start(ap,fmt); vfprintf(stderr,fmt,ap); va_end(ap);
}
static uintptr_t framebuffer() { return fbo; }
static retro_proc_address_t proc(const char* name) {
    auto p=eglGetProcAddress(name);
    if(!p) p=reinterpret_cast<__eglMustCastToProperFunctionPointerType>(dlsym(RTLD_DEFAULT,name));
    return reinterpret_cast<retro_proc_address_t>(p);
}
static bool environment(unsigned command, void* data) {
    switch(command) {
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
        *static_cast<const char**>(data)=directory; return true;
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
        static_cast<retro_log_callback*>(data)->log=logmessage; return true;
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
        *static_cast<unsigned*>(data)=0; return true;
    case RETRO_ENVIRONMENT_SET_VARIABLES:
        for(auto* v=static_cast<retro_variable*>(data);v&&v->key;++v) {
            std::string s=v->value?v->value:""; auto n=s.find("; ");
            s=n==std::string::npos?s:s.substr(n+2); options[v->key]=s.substr(0,s.find('|'));
        }
        return true;
    case RETRO_ENVIRONMENT_GET_VARIABLE: {
        auto* v=static_cast<retro_variable*>(data);
        const std::string key=v->key;
        if(key.find("-cpucore")!=std::string::npos) options[key]=cpu;
        if(key.find("-ThreadedRenderer")!=std::string::npos) options[key]="False";
        if(key.find("-rdp-plugin")!=std::string::npos) options[key]="gliden64";
        if(key.find("-rsp-plugin")!=std::string::npos) options[key]="hle";
        if(key.find("-gfxplugin")!=std::string::npos) options[key]="rice";
        if(key.find("-rspplugin")!=std::string::npos) options[key]="hle";
        if(key.find("-43screensize")!=std::string::npos) options[key]="320x240";
        if(key=="parallel-n64-screensize") options[key]="320x240";
        auto it=options.find(key); v->value=it==options.end()?nullptr:it->second.c_str();
        return v->value!=nullptr;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: *static_cast<bool*>(data)=false; return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE: *static_cast<bool*>(data)=true; return true;
    case RETRO_ENVIRONMENT_SET_HW_RENDER: {
        auto* p=static_cast<retro_hw_render_callback*>(data);
        if(p->context_type!=RETRO_HW_CONTEXT_OPENGLES3 && p->context_type!=RETRO_HW_CONTEXT_OPENGLES_VERSION &&
           !(baseline&&p->context_type==RETRO_HW_CONTEXT_OPENGLES2)) return false;
        p->get_current_framebuffer=framebuffer; p->get_proc_address=proc; hw=*p; return true;
    }
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS: return true;
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
    case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
    case RETRO_ENVIRONMENT_SET_GEOMETRY:
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO: return true;
    default: return false;
    }
}
static void video(const void* data,unsigned width,unsigned height,size_t) {
    if(data!=RETRO_HW_FRAME_BUFFER_VALID)return;
    ++videos;
    GLint previous;glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&previous);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,fbo);
    uint8_t pixel[4]{};
    glReadPixels(width/2,height/2,1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
    if(glGetError()==GL_NO_ERROR&&(pixel[0]>16||pixel[1]>16)) {
        if(recreated)++recreated_colored_samples;else ++colored_samples;
    }
    glBindFramebuffer(GL_READ_FRAMEBUFFER,previous);
}
static void sample(int16_t l,int16_t r) { ++audio_frames; if(l||r) ++audio_nonzero; }
static size_t batch(const int16_t* p,size_t n) { audio_frames+=n; for(size_t i=0;i<2*n;++i) if(p[i]) ++audio_nonzero; return n; }
static void poll() { ++polls; }
static int16_t input(unsigned p,unsigned,unsigned,unsigned) { if(p<4)++inputs[p]; return 0; }
static void check(bool ok,const char* what) { if(!ok) { fprintf(stderr,"FAIL %s EGL=%x GL=%x\n",what,eglGetError(),glGetError()); exit(20); } }
static void create_context() {
    const EGLint ca[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    const EGLint sa[]={EGL_WIDTH,640,EGL_HEIGHT,480,EGL_NONE};
    context=eglCreateContext(display,config,EGL_NO_CONTEXT,ca);
    surface=eglCreatePbufferSurface(display,config,sa);
    check(context!=EGL_NO_CONTEXT&&surface!=EGL_NO_SURFACE,"create context/surface");
    check(eglMakeCurrent(display,surface,surface,context),"make current");
    glGenFramebuffers(1,&fbo); glBindFramebuffer(GL_FRAMEBUFFER,fbo);
    glGenTextures(1,&texture); glBindTexture(GL_TEXTURE_2D,texture);
    glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,640,480,0,GL_RGBA,GL_UNSIGNED_BYTE,nullptr);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
    glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,0);
    glGenRenderbuffers(1,&depth); glBindRenderbuffer(GL_RENDERBUFFER,depth);
    glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH_COMPONENT24,640,480);
    glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,depth);
    check(glCheckFramebufferStatus(GL_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE,"frontend FBO");
    printf("GL vendor=%s renderer=%s version=%s\n",glGetString(GL_VENDOR),glGetString(GL_RENDERER),glGetString(GL_VERSION));
}
static void destroy_context() {
    glDeleteRenderbuffers(1,&depth); glDeleteTextures(1,&texture); glDeleteFramebuffers(1,&fbo);
    eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
    eglDestroySurface(display,surface); eglDestroyContext(display,context);
}
#define FN(n) reinterpret_cast<decltype(&n)>(dlsym(handle,#n))
int main(int argc,char** argv) {
    if(argc<5) { fprintf(stderr,"probe CORE ROM DIRECTORY CPU [FRAMES] [baseline]\n"); return 2; }
    setvbuf(stdout,nullptr,_IONBF,0); directory=argv[3];cpu=argv[4];
    unsigned frames=argc>5?strtoul(argv[5],nullptr,10):120;
    baseline=argc>6&&strcmp(argv[6],"baseline")==0;
    display=eglGetDisplay(EGL_DEFAULT_DISPLAY); check(display!=EGL_NO_DISPLAY,"display");
    check(eglInitialize(display,nullptr,nullptr),"eglInitialize");
    check(eglBindAPI(EGL_OPENGL_ES_API),"bind ES");
    EGLint count; const EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_DEPTH_SIZE,24,EGL_NONE};
    check(eglChooseConfig(display,attrs,&config,1,&count)&&count,"choose config"); create_context();
    void* handle=dlopen(argv[1],RTLD_NOW|RTLD_LOCAL); if(!handle) { fprintf(stderr,"%s\n",dlerror());return 3; }
    const char* required[]={"retro_set_environment","retro_set_video_refresh","retro_set_audio_sample","retro_set_audio_sample_batch",
        "retro_set_input_poll","retro_set_input_state","retro_init","retro_load_game","retro_run","retro_get_memory_data",
        "retro_get_memory_size","retro_serialize_size","retro_serialize","retro_unserialize","retro_unload_game","retro_deinit"};
    for(auto name:required) check(dlsym(handle,name)!=nullptr,name);
    FN(retro_set_environment)(environment); FN(retro_set_video_refresh)(video); FN(retro_set_audio_sample)(sample);
    FN(retro_set_audio_sample_batch)(batch); FN(retro_set_input_poll)(poll); FN(retro_set_input_state)(input);
    auto enable=reinterpret_cast<void(*)(bool)>(dlsym(handle,"retro_n64_arm32_set_diagnostics_enabled"));
    auto diag=reinterpret_cast<bool(*)(uint64_t*,size_t)>(dlsym(handle,"retro_n64_arm32_get_diagnostics"));
    auto reset=reinterpret_cast<void(*)()>(dlsym(handle,"retro_n64_arm32_reset_diagnostics"));
    if(!baseline)check(enable&&diag&&reset,"diagnostic exports");
    if(enable)enable(true);if(reset)reset(); FN(retro_init)();
    FILE* rom=fopen(argv[2],"rb"); check(rom,"fixture open");fseek(rom,0,SEEK_END);long bytes=ftell(rom);rewind(rom);
    std::vector<uint8_t> data(bytes); check(fread(data.data(),1,bytes,rom)==size_t(bytes),"fixture read");fclose(rom);
    retro_game_info game{argv[2],data.data(),data.size(),nullptr};check(FN(retro_load_game)(&game),"load game");
    check(hw.context_reset&&hw.context_destroy,"hardware callbacks");hw.context_reset();
    for(unsigned port=0;port<4;++port) FN(retro_set_controller_port_device)(port,RETRO_DEVICE_JOYPAD);
    std::vector<uint64_t> run_times;
    for(unsigned i=0;i<frames;++i) {auto start=now_ns();FN(retro_run)();run_times.push_back(now_ns()-start);}
    std::sort(run_times.begin(),run_times.end());
    if(!run_times.empty())printf("SYNTHETIC_RUN_NS p50=%llu p95=%llu p99=%llu samples=%u diagnostics=%s\n",
        (unsigned long long)run_times[run_times.size()/2],(unsigned long long)run_times[(run_times.size()-1)*95/100],
        (unsigned long long)run_times[(run_times.size()-1)*99/100],frames,enable?"enabled":"unavailable");
    auto* ram=static_cast<uint32_t*>(FN(retro_get_memory_data)(RETRO_MEMORY_SYSTEM_RAM));
    size_t ram_size=FN(retro_get_memory_size)(RETRO_MEMORY_SYSTEM_RAM); check(ram&&ram_size>=0x10044,"RDRAM export");
    uint32_t expected[]={0x4e363454,15,0xffffffff,0,0x40700000,5,2,1,0x22334455,1};
    printf("SIGNATURE"); for(unsigned i=0;i<10;++i) printf(" %08x",ram[0x10000/4+i]);puts("");
    bool cpu_oracle=true;
    for(unsigned i=0;i<10;++i)if(ram[0x10000/4+i]!=expected[i])cpu_oracle=false;
    size_t state_size=FN(retro_serialize_size)(); check(state_size>0&&state_size<64*1024*1024,"state size");
    std::vector<uint8_t> state(state_size);check(FN(retro_serialize)(state.data(),state.size()),"serialize");
    uint32_t saved_counter=ram[0x10040/4];FN(retro_run)();check(ram[0x10040/4]!=saved_counter,"CPU progress");
    check(FN(retro_unserialize)(state.data(),state.size()),"unserialize");
    check(ram[0x10040/4]==saved_counter,"state restores RDRAM counter");
    auto* save=static_cast<uint8_t*>(FN(retro_get_memory_data)(RETRO_MEMORY_SAVE_RAM));
    size_t save_size=FN(retro_get_memory_size)(RETRO_MEMORY_SAVE_RAM);check(save&&save_size>0,"SRAM aggregate");
    std::vector<uint8_t> original(save,save+save_size), fixture_save(save_size);
    for(size_t i=0;i<save_size;++i) fixture_save[i]=uint8_t(i*17+3);
    memcpy(save,fixture_save.data(),save_size);
    std::string save_path=std::string(directory)+"/probe-sram.bin";FILE* sf=fopen(save_path.c_str(),"wb");check(sf,"save open");
    check(fwrite(save,1,save_size,sf)==save_size,"save write");check(fclose(sf)==0,"save close");
    memset(save,0,save_size);sf=fopen(save_path.c_str(),"rb");check(sf,"save reopen");
    check(fread(save,1,save_size,sf)==save_size,"save read");fclose(sf);
    check(memcmp(save,fixture_save.data(),save_size)==0,"SRAM byte roundtrip");memcpy(save,original.data(),save_size);
    // Context recreation is deliberately in-process, with frontend resources replaced.
    hw.context_destroy();destroy_context();create_context();hw.context_reset();recreated=true;
    for(unsigned i=0;i<10;++i) FN(retro_run)();
    uint64_t counters[10]{};
    if(diag) {check(diag(counters,10),"diagnostics read");printf("COUNTERS");for(auto value:counters)printf(" %llu",static_cast<unsigned long long>(value));puts("");}
    else puts("COUNTERS unavailable (uninstrumented baseline; JIT execution unproven)");
    for(const auto& option:options)printf("OPTION %s=%s\n",option.first.c_str(),option.second.c_str());
    printf("DELIVERY video=%llu audio_frames=%llu audio_nonzero=%llu polls=%llu inputs=%llu,%llu,%llu,%llu state_bytes=%zu save_bytes=%zu\n",
        (unsigned long long)videos,(unsigned long long)audio_frames,(unsigned long long)audio_nonzero,(unsigned long long)polls,
        (unsigned long long)inputs[0],(unsigned long long)inputs[1],(unsigned long long)inputs[2],(unsigned long long)inputs[3],state_size,save_size);
    check(videos>0,"hardware video callback");check(audio_frames>0&&audio_nonzero>0,"nonzero audio delivery");
    printf("PIXELS colored_before=%llu colored_after_recreate=%llu (CPU-written VI framebuffer, center sample only)\n",
        (unsigned long long)colored_samples,(unsigned long long)recreated_colored_samples);
    check(colored_samples>0&&recreated_colored_samples>0,"VI pixels before/after context recreation");
    check(polls>0,"input polling");
    check(cpu_oracle,"CPU differential oracle");
    if(!baseline) {
        if(strstr(cpu,"dynamic"))check(counters[0]>0&&counters[1]>0,"real emitted ARM execution");
        else check(counters[0]==0,"interpreter emits no ARM blocks");
    }
    FN(retro_unload_game)();hw.context_destroy();FN(retro_deinit)();destroy_context();eglTerminate(display);
    puts("PROBE PASS (synthetic functional diagnostic; no TCL performance claim)");return 0;
}
