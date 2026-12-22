package dev.mauricio.mclauncher.launch

import dev.mauricio.mclauncher.instance.Instance

/** Cada etapa do README vira uma implementação desta interface. */
interface LaunchStep {
    val name: String
    fun run(instance: Instance)
}

class LaunchPipeline(private val steps: List<LaunchStep>) {
    /** Retorna true só se todas as etapas terminarem. Chamar fora da thread principal. */
    fun launch(instance: Instance, onStatus: (String) -> Unit): Boolean {
        if (steps.isEmpty()) {
            onStatus("Inicialização ainda não implementada")
            return false
        }
        for (step in steps) {
            onStatus(step.name)
            try {
                step.run(instance)
            } catch (e: Exception) {
                onStatus("Falha em ${step.name}: ${e.message}")
                return false
            }
        }
        return true
    }
}
