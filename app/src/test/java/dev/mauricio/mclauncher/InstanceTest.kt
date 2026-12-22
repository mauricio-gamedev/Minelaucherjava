package dev.mauricio.mclauncher

import dev.mauricio.mclauncher.instance.Instance
import org.junit.Assert.assertEquals
import org.junit.Test

class InstanceTest {
    @Test fun javaPorVersao() {
        val casos = mapOf("1.16.5" to 8, "1.17" to 17, "1.20.4" to 17, "1.20.5-rc1" to 21,
            "1.21.4" to 21, "26.1" to 25, "24w14a" to null)
        casos.forEach { (v, java) -> assertEquals(v, java, Instance("t", v).javaVersion) }
    }
}
