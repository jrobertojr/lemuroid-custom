package com.swordfish.lemuroid.app.shared.coreoptions

import com.swordfish.lemuroid.lib.core.CoreVariable
import com.swordfish.libretrodroid.Variable
import java.io.Serializable

data class CoreOption(
    val variable: CoreVariable,
    val name: String,
    val optionValues: List<String>,
) : Serializable {
    // LibretroDroid presents OpenGL ES surfaces, not Vulkan/Direct3D contexts.
    fun forSupportedFrontend(): CoreOption? {
        val renderer = variable.key.contains("renderer", ignoreCase = true) ||
            variable.key.contains("backend", ignoreCase = true)
        val supported = if (renderer) optionValues.filterNot {
            it.contains("vulkan", ignoreCase = true) || it.equals("hardware_vk", ignoreCase = true) ||
                it.contains("d3d", ignoreCase = true) || it.contains("direct3d", ignoreCase = true)
        } else optionValues
        return if (supported.isEmpty()) null else copy(optionValues = supported)
    }

    companion object {
        fun fromLibretroDroidVariable(variable: Variable): CoreOption {
            val parts = requireNotNull(variable.description).split(';', limit = 2)
            val name = parts.first().trim()
            val values = parts.getOrNull(1)?.trim()?.split('|')?.filter { it.isNotBlank() }?.distinct().orEmpty()
            require(values.isNotEmpty())
            val coreVariable = CoreVariable(variable.key!!, variable.value!!)
            return CoreOption(coreVariable, name, values)
        }
    }
}
