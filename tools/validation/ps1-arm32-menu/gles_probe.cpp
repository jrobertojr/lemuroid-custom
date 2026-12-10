// GPL-3.0-or-later. Isolated synthetic integration test; no player data.
#include <libretro.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <dlfcn.h>
#include <cstdio>
#include <cstring>
#include <map>
#include <string>
#include <vector>

static const char* directory;
static std::map<std::string, std::string> options;
static retro_hw_render_callback hardware{};
static EGLDisplay display = EGL_NO_DISPLAY;
static EGLContext context = EGL_NO_CONTEXT;
static EGLSurface surface = EGL_NO_SURFACE;
static unsigned frames = 0, colored = 0, width = 0, height = 0;
static bool requested = false;
static bool badRequest = false;
static uintptr_t framebuffer() { return 0; }
static retro_proc_address_t proc(const char* name) {
    auto result = reinterpret_cast<retro_proc_address_t>(eglGetProcAddress(name));
    if (!result) result = reinterpret_cast<retro_proc_address_t>(dlsym(RTLD_DEFAULT, name));
    return result;
}
static bool environment(unsigned cmd, void* data) {
    switch (cmd) {
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
        *static_cast<const char**>(data) = directory; return true;
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
        *static_cast<unsigned*>(data) = 0; return false;
    case RETRO_ENVIRONMENT_SET_VARIABLES:
        for (auto* v = static_cast<retro_variable*>(data); v->key; ++v) {
            std::string value = v->value;
            auto start = value.find("; ");
            if (start == std::string::npos) return false;
            value = value.substr(start + 2);
            options[v->key] = value.substr(0, value.find('|'));
        }
        return true;
    case RETRO_ENVIRONMENT_GET_VARIABLE: {
        auto* v = static_cast<retro_variable*>(data);
        auto found = options.find(v->key);
        v->value = found == options.end() ? nullptr : found->second.c_str();
        return v->value != nullptr;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
        *static_cast<bool*>(data) = false; return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE:
        *static_cast<bool*>(data) = true; return true;
    case RETRO_ENVIRONMENT_GET_PREFERRED_HW_RENDER:
        *static_cast<unsigned*>(data) = RETRO_HW_CONTEXT_OPENGLES3; return true;
    case RETRO_ENVIRONMENT_SET_HW_RENDER: {
        auto* cb = static_cast<retro_hw_render_callback*>(data);
        std::printf("REQUEST type=%u version=%u.%u\n", cb->context_type, cb->version_major, cb->version_minor);
        // OPENGLES3 denotes ES3.0; major/minor fields apply only to OPENGLES_VERSION.
        if (!requested && cb->context_type != RETRO_HW_CONTEXT_OPENGLES3) badRequest = true;
        requested = true;
        if (cb->context_type != RETRO_HW_CONTEXT_OPENGLES3)
            return false;
        cb->get_current_framebuffer = framebuffer;
        cb->get_proc_address = proc;
        hardware = *cb;
        return true;
    }
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
    case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
    case RETRO_ENVIRONMENT_SET_GEOMETRY: return true;
    default: return false;
    }
}
static void video(const void* data, unsigned w, unsigned h, size_t) {
    if (data != RETRO_HW_FRAME_BUFFER_VALID || !w || !h) return;
    ++frames; width = w; height = h;
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    std::vector<unsigned char> pixels(w * h * 4);
    glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels.data());
    if (glGetError() != GL_NO_ERROR) return;
    unsigned count = 0;
    for (size_t i = 0; i < pixels.size(); i += 4)
        if (pixels[i] > 128 && pixels[i+1] < 32 && pixels[i+2] < 32) ++count;
    if (count > 100) ++colored;
}
static void audio(int16_t, int16_t) {}
static size_t batch(const int16_t*, size_t n) { return n; }
static void poll() {}
static int16_t input(unsigned, unsigned, unsigned, unsigned) { return 0; }
#define CALL(n) reinterpret_cast<decltype(&n)>(dlsym(handle, #n))
#define CHECK(x) do { if (!(x)) { std::fprintf(stderr, "FAIL line%d: %s EGL=%x GL=%x\n", __LINE__, #x, eglGetError(), glGetError()); return 1; } } while (0)
int main(int argc, char** argv) {
    CHECK(argc == 3); directory = argv[2];
    display = eglGetDisplay(EGL_DEFAULT_DISPLAY); CHECK(display != EGL_NO_DISPLAY);
    EGLint major, minor; CHECK(eglInitialize(display, &major, &minor));
    CHECK(eglBindAPI(EGL_OPENGL_ES_API));
    const EGLint attributes[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE};
    EGLConfig config; EGLint count; CHECK(eglChooseConfig(display, attributes, &config, 1, &count) && count == 1);
    const EGLint surfaceAttributes[] = {EGL_WIDTH, 1024, EGL_HEIGHT, 512, EGL_NONE};
    surface = eglCreatePbufferSurface(display, config, surfaceAttributes); CHECK(surface != EGL_NO_SURFACE);
    const EGLint contextAttributes[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    context = eglCreateContext(display, config, EGL_NO_CONTEXT, contextAttributes); CHECK(context != EGL_NO_CONTEXT);
    CHECK(eglMakeCurrent(display, surface, surface, context));
    std::printf("GPU=%s GL=%s\n", glGetString(GL_RENDERER), glGetString(GL_VERSION));
    void* handle = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL); CHECK(handle);
    CALL(retro_set_environment)(environment); CALL(retro_set_video_refresh)(video);
    CALL(retro_set_audio_sample)(audio); CALL(retro_set_audio_sample_batch)(batch);
    CALL(retro_set_input_poll)(poll); CALL(retro_set_input_state)(input); CALL(retro_init)();
    options["swanstation_GPU_Renderer"] = "OpenGL";
    options["swanstation_GPU_ResolutionScale"] = "1";
    options["swanstation_CPU_ExecutionMode"] = "Recompiler";
    CHECK(CALL(retro_load_game)(nullptr));
    CHECK(requested && !badRequest && hardware.context_reset);
    hardware.context_reset();
    for (unsigned i = 0; i < 60; ++i) CALL(retro_run)();
    auto* ram = static_cast<uint8_t*>(CALL(retro_get_memory_data)(RETRO_MEMORY_SYSTEM_RAM));
    CHECK(ram); uint32_t marker; std::memcpy(&marker, ram, 4); CHECK(marker == 0x12345678);
    CHECK(frames && colored);
    CALL(retro_unload_game)(); if (hardware.context_destroy) hardware.context_destroy(); CALL(retro_deinit)();
    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(display, context); eglDestroySurface(display, surface); eglTerminate(display);
    std::printf("GLES PASS: GLES3.0 first; GPU readback red fixture; frames=%u colored=%u size=%ux%u\n", frames, colored, width, height);
}
