LOCAL_PATH := $(call my-dir)
SOURCES_C :=
SOURCES_CXX :=
SOURCES_ASM :=
SOURCES_NASM :=
INCFLAGS :=
COREFLAGS :=
GLFLAGS :=
DYNAFLAGS :=
LDFLAGS :=
ROOT_DIR := $(abspath $(LOCAL_PATH)/..)
LIBRETRO_DIR := $(ROOT_DIR)/libretro
platform := android
GLES3 := 1
LLE := 1
HAVE_NEON := 0
WITH_DYNAREC := none
ifeq ($(TARGET_ARCH_ABI),armeabi-v7a)
 WITH_DYNAREC := arm
endif
ifeq ($(TARGET_ARCH_ABI),arm64-v8a)
 WITH_DYNAREC := aarch64
endif
ifeq ($(TARGET_ARCH_ABI),x86_64)
 WITH_DYNAREC := x86_64
endif
include $(ROOT_DIR)/Makefile.common
ifeq ($(TARGET_ARCH_ABI),armeabi-v7a)
 SOURCES_ASM += $(LIBRETRO_COMM_DIR)/audio/conversion/float_to_s16_neon.S $(LIBRETRO_COMM_DIR)/audio/conversion/s16_to_float_neon.S $(LIBRETRO_COMM_DIR)/audio/resampler/drivers/sinc_resampler_neon.S
endif
include $(CLEAR_VARS)
LOCAL_MODULE := mupen64plus_legacy_libretro_android
LOCAL_SRC_FILES := $(SOURCES_C) $(SOURCES_CXX) $(SOURCES_ASM)
LOCAL_CFLAGS := -fcommon -O2 -fsigned-char -fno-strict-aliasing -fvisibility=hidden -DANDROID -DOS_LINUX -DEGL_EGLEXT_PROTOTYPES -D__LIBRETRO__ -DUSE_FILE32API -DM64P_PLUGIN_API -DM64P_CORE_PROTOTYPES -D_ENDUSER_RELEASE -DSINC_LOWER_QUALITY -DTXFILTER_LIB -D__VEC4_OPT -DMUPENPLUSAPI -DGIT_VERSION=\"ab8134a\" $(INCFLAGS) $(COREFLAGS) $(GLFLAGS) $(DYNAFLAGS)
LOCAL_CPPFLAGS := -std=c++11 -fexceptions -frtti
LOCAL_LDLIBS := -llog -lz -lGLESv3 -lEGL
LOCAL_LDFLAGS := -Wl,--version-script=$(LIBRETRO_DIR)/link.T
LOCAL_ARM_MODE := arm
include $(BUILD_SHARED_LIBRARY)
