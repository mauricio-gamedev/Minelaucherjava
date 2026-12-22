package dev.mauricio.mclauncher.launch

import dev.mauricio.mclauncher.instance.Instance

/** Cada etapa do README vira uma implementação desta interface. */
interface LaunchStep {
    val name: String
    fun run(instance: Instance)
}

class LaunchPipeline(private val steps: List<LaunchStep>) {
    fun launch(instance: Instance, onStatus: (String) -> Unit) {
        if (steps.isEmpty()) return onStatus("Inicialização ainda não implementada")
        for (step in steps) {
            onStatus(step.name)
            step.run(instance)
        }
    }
}
