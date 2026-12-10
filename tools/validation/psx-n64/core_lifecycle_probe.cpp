// No ROM, BIOS, player preferences or saves are read/written by this probe.
#include <libretro.h>
#include <dlfcn.h>
#include <cstdio>
#include <cstring>
#include <map>
#include <string>

static const char* directory;
static std::map<std::string, std::string> options;
static bool environment(unsigned command, void* data) {
    switch (command) {
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
        *static_cast<const char**>(data) = directory; return true;
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
        // Match the actual LibretroDroid 0.14 frontend: original option API only.
        *static_cast<unsigned*>(data) = 0; return false;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS:
        for (auto* v = static_cast<retro_core_option_definition*>(data); v && v->key; ++v)
            options[v->key] = v->default_value ? v->default_value : v->values[0].value;
        return true;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL: {
        auto* intl = static_cast<retro_core_options_intl*>(data);
        return environment(RETRO_ENVIRONMENT_SET_CORE_OPTIONS, const_cast<retro_core_option_definition*>(intl->us));
    }
    case RETRO_ENVIRONMENT_SET_VARIABLES:
        for (auto* v = static_cast<retro_variable*>(data); v && v->key; ++v) {
            std::string value = v->value ? v->value : "";
            auto start = value.find("; ");
            value = start == std::string::npos ? value : value.substr(start + 2);
            options[v->key] = value.substr(0, value.find('|'));
        }
        return true;
    case RETRO_ENVIRONMENT_GET_VARIABLE: {
        auto* v = static_cast<retro_variable*>(data);
        auto it = options.find(v->key);
        v->value = it == options.end() ? nullptr : it->second.c_str();
        return v->value != nullptr;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
        *static_cast<bool*>(data) = false; return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE:
        *static_cast<bool*>(data) = true; return true;
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        return true;
    default: return false;
    }
}
static void video(const void*, unsigned, unsigned, size_t) {}
static void audio(int16_t, int16_t) {}
static size_t batch(const int16_t*, size_t n) { return n; }
static void poll() {}
static int16_t input(unsigned, unsigned, unsigned, unsigned) { return 0; }
#define CALL(n) reinterpret_cast<decltype(&n)>(dlsym(handle, #n))
int main(int argc, char** argv) {
    if (argc < 3) return 2;
    directory = argv[2];
    void* handle = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
    if (!handle) { std::fprintf(stderr, "%s\n", dlerror()); return 3; }
    const char* symbols[] = {"retro_api_version", "retro_get_system_info", "retro_init", "retro_deinit",
        "retro_set_environment", "retro_set_video_refresh", "retro_set_audio_sample", "retro_set_audio_sample_batch",
        "retro_set_input_poll", "retro_set_input_state", "retro_set_controller_port_device", "retro_load_game",
        "retro_run", "retro_serialize", "retro_unserialize", "retro_get_memory_data", "retro_get_memory_size"};
    for (const auto* name : symbols) if (!dlsym(handle, name)) { std::fprintf(stderr, "Missing %s\n", name); return 4; }
    if (CALL(retro_api_version)() != RETRO_API_VERSION) return 5;
    CALL(retro_set_environment)(environment);
    CALL(retro_set_video_refresh)(video); CALL(retro_set_audio_sample)(audio); CALL(retro_set_audio_sample_batch)(batch);
    CALL(retro_set_input_poll)(poll); CALL(retro_set_input_state)(input);
    CALL(retro_init)();
    retro_system_info info{}; CALL(retro_get_system_info)(&info);
    // Exercise callback order and both PlayStation device IDs without a loaded game.
    CALL(retro_set_controller_port_device)(0, RETRO_DEVICE_JOYPAD);
    if (info.library_name && std::strstr(info.library_name, "DuckStation")) {
        CALL(retro_set_controller_port_device)(0, RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_ANALOG, 0));
        CALL(retro_set_controller_port_device)(0, RETRO_DEVICE_JOYPAD);
    }
    std::printf("CORE name=%s version=%s options=%zu\n", info.library_name, info.library_version, options.size());
    for (int i = 3; i < argc; ++i) {
        auto it = options.find(argv[i]);
        if (it == options.end()) { std::fprintf(stderr, "Missing option %s\n", argv[i]); return 6; }
        std::printf("OPTION %s default=%s\n", argv[i], it->second.c_str());
    }
    CALL(retro_deinit)();
    std::puts("LIFECYCLE PASS");
    return 0;
}
