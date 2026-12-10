"""Developer helper: apply the candidate's reviewed changes to a clean pinned tree."""
from pathlib import Path
import sys

root = Path(sys.argv[1])
def replace(name, old, new):
    path = root / name
    text = path.read_text(encoding='utf-8')
    if old not in text:
        raise ValueError((name, old))
    path.write_text(text.replace(old, new), encoding='utf-8', newline='\n')

replace('src/libretro/CMakeLists.txt', 'OUTPUT_NAME "swanstation_libretro_android"', 'OUTPUT_NAME "ps1_arm32_experimental_libretro_android"')
replace('src/libretro/CMakeLists.txt', 'target_link_libraries(swanstation_libretro PRIVATE core common glad vulkan-loader libretro-common)', 'target_link_libraries(swanstation_libretro PRIVATE core common glad vulkan-loader libretro-common)\nif(ANDROID)\n  target_link_libraries(swanstation_libretro PRIVATE c++_static c++abi)\nendif()')
replace('src/libretro/libretro_host_interface.cpp', 'info->library_name = "SwanStation";', 'info->library_name = "PS1 ARM32 Experimental";')
replace('src/libretro/libretro_host_interface.cpp', 'info->library_version = "1.0.0 " GIT_VERSION;', 'info->library_version = "631f0fb-lemuroid-arm32.1";')
replace('src/libretro/libretro_host_interface.cpp', '(preferred_renderer == RETRO_HW_CONTEXT_OPENGLES2 || preferred_renderer == RETRO_HW_CONTEXT_OPENGLES_VERSION)', '(preferred_renderer == RETRO_HW_CONTEXT_OPENGLES2 || preferred_renderer == RETRO_HW_CONTEXT_OPENGLES3 ||\n         preferred_renderer == RETRO_HW_CONTEXT_OPENGLES_VERSION)')
replace('src/core/gpu_hw_opengl.cpp', 'std::array<std::tuple<uint32_t, uint32_t>, 11> desktop_versions_to_try', 'std::array<std::tuple<uint32_t, uint32_t>, 4> desktop_versions_to_try')
replace('src/core/gpu_hw_opengl.cpp', 'std::array<std::tuple<uint32_t, uint32_t>, 4> es_versions_to_try = {{{3, 2}, {3, 1}, {3, 0}}}', 'std::array<std::tuple<uint32_t, uint32_t>, 3> es_versions_to_try = {{{3, 0}, {3, 1}, {3, 2}}}')
replace('src/libretro/libretro_host_interface.cpp', '"duckstation_shared_card_%d.mcd"', '"ps1_arm32_experimental_card_%d.mcd"')
replace('src/libretro/libretro_host_interface.cpp', '"swanstation" FS_OSPATH_SEPARATOR_STR, cache_directory_ptr', '"ps1_arm32_experimental" FS_OSPATH_SEPARATOR_STR, cache_directory_ptr')
replace('src/libretro/libretro_host_interface.cpp', '  m_display->DestroyRenderDevice();\n  m_display.reset();', '  m_display->DestroyRenderDevice();\n  m_display.reset();\n  // A frontend may deliver context_destroy after retro_unload_game.\n  // The GPU and its display are gone, so it must not recreate a software GPU.\n  m_using_hardware_renderer = false;')
# The frontend already passes a core-private save directory. Do not append twice.
replace('src/libretro/libretro_host_interface.cpp', 'MemoryCard* const card               = g_pad.GetMemoryCard(0);\n      MemoryCardImage::DataArray& data', 'MemoryCard* const card               = g_pad.GetMemoryCard(0);\n      if (!card)\n        break;\n      MemoryCardImage::DataArray& data')
# Framebuffer pitch is bytes, not pixels. Validate the optional frontend buffer
# before any border writes; use the same tested helper for offset arithmetic.
replace('src/libretro/libretro_host_display.cpp', '#include "libretro_host_display.h"', '#include "libretro_host_display.h"\n#include "software_framebuffer_border.h"')
start = '  if (g_retro_environment_callback(RETRO_ENVIRONMENT_GET_CURRENT_SOFTWARE_FRAMEBUFFER, &m_software_fb) &&\n      m_software_fb.format == retro_pf)'
replace('src/libretro/libretro_host_display.cpp', start, '  if (g_retro_environment_callback(RETRO_ENVIRONMENT_GET_CURRENT_SOFTWARE_FRAMEBUFFER, &m_software_fb) &&\n      m_software_fb.data && m_software_fb.format == retro_pf &&\n      m_software_fb.width >= full_width && m_software_fb.height >= full_height &&\n      m_software_fb.pitch >= static_cast<size_t>(full_width) * pixel_size &&\n      m_software_fb.pitch <= UINT32_MAX)')
p = root / 'src/libretro/libretro_host_display.cpp'
text = p.read_text()
begin = text.index('    uint8_t* pixel_start =')
end = text.index('    m_frame_buffer_pitch =', begin)
text = text[:begin] + '    ClearSoftwareFramebufferBorders(m_software_fb.data, pitch, pixel_size, active_left, active_right,\n                                    active_top, active_bottom, width, height);\n\n' + text[end:]
p.write_text(text, newline='\n')
header = '''// Copyright 2026 Lemuroid contributors. GPL-3.0-or-later.
#pragma once
#include <cstddef>
#include <cstdint>
#include <cstring>

// pitch is a byte count. Clear only the border; preserve the active rectangle
// and padding owned by the frontend. Preconditions are validated by the caller.
inline void ClearSoftwareFramebufferBorders(void* buffer, size_t pitch, uint32_t pixel_size,
  uint32_t left, uint32_t right, uint32_t top, uint32_t bottom, uint32_t width, uint32_t height)
{
  auto* row = static_cast<uint8_t*>(buffer);
  const size_t row_bytes = static_cast<size_t>(left + width + right) * pixel_size;
  for (uint32_t y = 0; y < top; ++y, row += pitch)
    std::memset(row, 0, row_bytes);
  for (uint32_t y = 0; y < height; ++y, row += pitch)
  {
    std::memset(row, 0, static_cast<size_t>(left) * pixel_size);
    std::memset(row + static_cast<size_t>(left + width) * pixel_size, 0, static_cast<size_t>(right) * pixel_size);
  }
  for (uint32_t y = 0; y < bottom; ++y, row += pitch)
    std::memset(row, 0, row_bytes);
}
'''
(root / 'src/libretro/software_framebuffer_border.h').write_text(header, newline='\n')
