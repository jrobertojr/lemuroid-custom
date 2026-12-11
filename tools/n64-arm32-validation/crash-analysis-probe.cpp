// Isolated controlled cleanup ordering regression. CC0. No app/player files.
#define main existing_functional_probe_main
#include "probe.cpp"
#undef main

static void stage(const char* name) {
    const auto* renderer=glGetString(GL_RENDERER);
    printf("STAGE %s egl_context=%p renderer=%s\n",name,
        reinterpret_cast<void*>(eglGetCurrentContext()),renderer?reinterpret_cast<const char*>(renderer):"<null>");
    fflush(stdout);fflush(stderr);
}

int main(int argc,char** argv) {
    if(argc!=5) {fprintf(stderr,"usage: core.so fixture.z64 isolated-dir clean|detached|frontend-order|pregl\n");return 2;}
    directory=argv[3];cpu="dynamic_recompiler";baseline=true;
    const std::string mode=argv[4];
    check(mode=="clean"||mode=="detached"||mode=="frontend-order"||mode=="pregl","mode");
    setvbuf(stdout,nullptr,_IONBF,0);setvbuf(stderr,nullptr,_IONBF,0);
    void* handle=dlopen(argv[1],RTLD_NOW|RTLD_LOCAL);check(handle,"dlopen");
    FN(retro_set_environment)(environment);FN(retro_set_video_refresh)(video);
    FN(retro_set_audio_sample)(sample);FN(retro_set_audio_sample_batch)(batch);
    FN(retro_set_input_poll)(poll);FN(retro_set_input_state)(input);
    options["mupen64plus-EnableShadersStorage"]="True";
    FN(retro_init)();stage("after-init");
    FILE* rom=fopen(argv[2],"rb");check(rom,"fixture-open");fseek(rom,0,SEEK_END);
    const long bytes=ftell(rom);rewind(rom);std::vector<uint8_t> data(bytes);
    check(fread(data.data(),1,data.size(),rom)==data.size(),"fixture-read");fclose(rom);
    retro_game_info game{argv[2],data.data(),data.size(),nullptr};
    check(FN(retro_load_game)(&game),"load");stage("after-load");
    if(mode!="pregl") {
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);check(display!=EGL_NO_DISPLAY,"display");
        check(eglInitialize(display,nullptr,nullptr),"eglInitialize");
        const EGLint attributes[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_DEPTH_SIZE,24,EGL_NONE};
        EGLint count=0;check(eglChooseConfig(display,attributes,&config,1,&count)&&count==1,"config");
        create_context();check(hw.context_reset&&hw.context_destroy,"callbacks");
        hw.context_reset();stage("after-reset");
        for(int i=0;i<4;++i)FN(retro_run)();stage("after-run");
        if(mode=="frontend-order") {hw.context_destroy();stage("after-context-destroy");}
        if(mode=="detached"||mode=="frontend-order") {
            check(eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT),"detach");
            stage("after-detach");
        }
    }
    stage("before-unload");FN(retro_unload_game)();stage("after-unload");
    FN(retro_deinit)();stage("after-deinit");
    // Process exit releases EGL; avoid any additional lifecycle calls in this focused test.
    puts("CLEANUP PROBE PASS");return 0;
}
