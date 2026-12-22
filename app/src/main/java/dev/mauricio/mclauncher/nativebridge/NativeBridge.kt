package dev.mauricio.mclauncher.nativebridge

class NativeBridge {
    external fun add(left: Int, right: Int): Int

    companion object {
        init {
            System.loadLibrary("jvm_bridge")
        }
    }
}
