// Original integration fixture. No player BIOS, ROM, preferences or saves.
#include <libretro.h>
#include <dlfcn.h>
#include <cstdio>
#include <cstring>
#include <string>
#include <map>
#include <vector>
#include <sys/stat.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
static const char* directory;
static std::map<std::string,std::string> options;
static size_t videos=0,audioframes=0,nonblack=0,nonaudio=0;
static bool hardware=false;
static retro_hw_render_callback hw{};
static uintptr_t framebuffer(){return 0;}
static retro_proc_address_t proc(const char* name){return reinterpret_cast<retro_proc_address_t>(eglGetProcAddress(name));}
static bool env(unsigned cmd,void* p) {
 switch(cmd) {
 case RETRO_ENVIRONMENT_GET_PREFERRED_HW_RENDER: *static_cast<unsigned*>(p)=RETRO_HW_CONTEXT_OPENGLES3;return true;
 case RETRO_ENVIRONMENT_SET_HW_RENDER: {
  if(!hardware)return false;
  auto* cb=static_cast<retro_hw_render_callback*>(p);
  std::printf("HW_REQUEST type=%u major=%u minor=%u\n",cb->context_type,cb->version_major,cb->version_minor);
  if(cb->context_type!=RETRO_HW_CONTEXT_OPENGLES3)return false;
  cb->get_current_framebuffer=framebuffer;cb->get_proc_address=proc;hw=*cb;return true;
 }
 case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
 case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
 case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY: *static_cast<const char**>(p)=directory; return true;
 case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION: *static_cast<unsigned*>(p)=0; return false;
 case RETRO_ENVIRONMENT_SET_VARIABLES:
  for(auto* v=static_cast<retro_variable*>(p);v->key;++v) {
   std::string text=v->value; auto start=text.find("; "); text=text.substr(start+2); options[v->key]=text.substr(0,text.find('|'));
  } return true;
 case RETRO_ENVIRONMENT_GET_VARIABLE: {
  auto* v=static_cast<retro_variable*>(p); auto it=options.find(v->key); v->value=it==options.end()?nullptr:it->second.c_str(); return v->value!=nullptr;
 }
 case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: *static_cast<bool*>(p)=false;return true;
 case RETRO_ENVIRONMENT_GET_CAN_DUPE: *static_cast<bool*>(p)=true;return true;
 case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
 case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
 case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
 case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
 case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
 case RETRO_ENVIRONMENT_SET_GEOMETRY:return true;
 default:return false;
 }
}
static void video(const void* p,unsigned w,unsigned h,size_t pitch) {
 if(!p||!w||!h)return;
 ++videos;
 if(p==RETRO_HW_FRAME_BUFFER_VALID) {
  std::vector<uint8_t> pixels(w*h*4);glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels.data());
  for(size_t i=0;i<pixels.size();i+=4)if(pixels[i]||pixels[i+1]||pixels[i+2])++nonblack;
 } else if(pitch) {
  auto* bytes=static_cast<const uint8_t*>(p);
  for(unsigned y=0;y<h;++y)for(unsigned x=0;x<w*2;++x)if(bytes[y*pitch+x])++nonblack;
 }
}
static void audio(int16_t l,int16_t r) {++audioframes;if(l||r)++nonaudio;}
static size_t batch(const int16_t* data,size_t count) {audioframes+=count;for(size_t i=0;i<count*2;++i)if(data[i])++nonaudio;return count;}
static void poll(){}
static int16_t input(unsigned,unsigned,unsigned,unsigned){return 0;}
#define CALL(n) reinterpret_cast<decltype(&n)>(dlsym(handle,#n))
#define CHECK(x) do {if(!(x)){std::fprintf(stderr,"FAIL line%d: %s\n",__LINE__,#x);return 1;}}while(0)
int main(int argc,char** argv) {
 setvbuf(stdout,nullptr,_IONBF,0);
 CHECK(argc>=3&&argc<=5);directory=argv[2];hardware=argc>=4;
 EGLDisplay display=EGL_NO_DISPLAY;EGLContext context=EGL_NO_CONTEXT;EGLSurface surface=EGL_NO_SURFACE;
 if(hardware) {
  display=eglGetDisplay(EGL_DEFAULT_DISPLAY);CHECK(display!=EGL_NO_DISPLAY);CHECK(eglInitialize(display,nullptr,nullptr));
  const EGLint attributes[]={EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE};
  EGLConfig config;EGLint count;CHECK(eglChooseConfig(display,attributes,&config,1,&count)&&count==1);
  const EGLint pbuffer[]={EGL_WIDTH,1024,EGL_HEIGHT,512,EGL_NONE};surface=eglCreatePbufferSurface(display,config,pbuffer);CHECK(surface!=EGL_NO_SURFACE);
  const EGLint ctx[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};context=eglCreateContext(display,config,EGL_NO_CONTEXT,ctx);CHECK(context!=EGL_NO_CONTEXT);
  CHECK(eglMakeCurrent(display,surface,surface,context));std::printf("GPU %s\n",glGetString(GL_RENDERER));
 }
 void* handle=dlopen(argv[1],RTLD_NOW|RTLD_LOCAL);CHECK(handle);
 CALL(retro_set_environment)(env);CALL(retro_set_video_refresh)(video);CALL(retro_set_audio_sample)(audio);
 CALL(retro_set_audio_sample_batch)(batch);CALL(retro_set_input_poll)(poll);CALL(retro_set_input_state)(input);
 CALL(retro_init)();
 options["swanstation_GPU_Renderer"]=hardware?"OpenGL":"Software";
 options["swanstation_CPU_ExecutionMode"]="Recompiler";
 options["swanstation_CPU_FastmemMode"]="LUT";
 options["swanstation_MemoryCards_Card1Type"]="Libretro";
 options["swanstation_MemoryCards_Card2Type"]="Shared";
 CHECK(CALL(retro_load_game)(nullptr));
 if(hardware){CHECK(hw.context_reset);hw.context_reset();}
 CALL(retro_set_controller_port_device)(0,RETRO_DEVICE_JOYPAD);
 for(int i=0;i<60;++i)CALL(retro_run)();
 auto* ram=static_cast<uint8_t*>(CALL(retro_get_memory_data)(RETRO_MEMORY_SYSTEM_RAM));CHECK(ram);
 uint32_t marker;std::memcpy(&marker,ram,4);CHECK(marker==0x12345678);
 CHECK(CALL(retro_get_memory_size)(RETRO_MEMORY_SAVE_RAM)==128*1024);
 auto* sram=static_cast<uint8_t*>(CALL(retro_get_memory_data)(RETRO_MEMORY_SAVE_RAM));CHECK(sram);
 sram[120000]=0x73;
 std::vector<uint8_t> state(CALL(retro_serialize_size)());CHECK(!state.empty());CHECK(CALL(retro_serialize)(state.data(),state.size()));
 uint32_t counter;std::memcpy(&counter,ram+4,4);
 sram[120000]=0x19;
 CALL(retro_set_controller_port_device)(0,RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_ANALOG,0));
 for(int i=0;i<30;++i)CALL(retro_run)();
 uint32_t advanced;std::memcpy(&advanced,ram+4,4);CHECK(advanced!=counter);
 CHECK(CALL(retro_unserialize)(state.data(),state.size()));
 ram=static_cast<uint8_t*>(CALL(retro_get_memory_data)(RETRO_MEMORY_SYSTEM_RAM));
 uint32_t restored;std::memcpy(&restored,ram+4,4);CHECK(counter==restored);
 sram=static_cast<uint8_t*>(CALL(retro_get_memory_data)(RETRO_MEMORY_SAVE_RAM));CHECK(sram&&sram[120000]==0x73);
 CHECK(videos>0);CHECK(nonblack>0);
 CALL(retro_reset)();for(int i=0;i<10;++i)CALL(retro_run)();
 if(hardware&&argc==5){hw.context_destroy();for(int i=0;i<10;++i)CALL(retro_run)();std::puts("ACTIVE_CONTEXT_DESTROY fallback run passed");}
 CALL(retro_unload_game)();CHECK(CALL(retro_get_memory_data)(RETRO_MEMORY_SAVE_RAM)==nullptr);
 if(hardware&&hw.context_destroy)hw.context_destroy();
 CALL(retro_deinit)();
 std::printf("RUNTIME PASS marker/counter/%s/video/state/SRAM/reset/digital-analog-callbacks; frames=%zu nonblack=%zu audio_frames=%zu nonzero_audio_samples=%zu state_bytes=%zu CPU_option=Recompiler\n",hardware?"GLES3":"software",videos,nonblack,audioframes,nonaudio,state.size());
 if(hardware){eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);eglDestroyContext(display,context);eglDestroySurface(display,surface);eglTerminate(display);}
}
