package dev.mauricio.mclauncher.device

import android.app.ActivityManager
import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20

enum class Gpu { MALI, ADRENO, XCLIPSE, OTHER }

data class DeviceProfile(val gpu: Gpu, val gpuName: String, val ramMb: Int) {
    /** Heap conservador: deixa RAM para o Android e para o driver. */
    val heapMb get() = (ramMb * 35 / 100).coerceIn(1024, 3072)

    companion object {
        fun detect(context: Context): DeviceProfile {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
            val name = gpuName()
            val gpu = when {
                name.contains("Mali", true) -> Gpu.MALI
                name.contains("Adreno", true) -> Gpu.ADRENO
                name.contains("Xclipse", true) -> Gpu.XCLIPSE
                else -> Gpu.OTHER
            }
            return DeviceProfile(gpu, name, (info.totalMem / 1048576).toInt())
        }

        /** Cria um contexto EGL temporário só para ler o nome da GPU. */
        private fun gpuName(): String {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val v = IntArray(2)
            if (!EGL14.eglInitialize(display, v, 0, v, 1)) return "desconhecida"
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val attrs = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0)
            val config = configs[0] ?: return "desconhecida"
            val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            val surface = EGL14.eglCreatePbufferSurface(display, config,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            EGL14.eglMakeCurrent(display, surface, surface, context)
            val name = GLES20.glGetString(GLES20.GL_RENDERER) ?: "desconhecida"
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            return name
        }
    }
}
