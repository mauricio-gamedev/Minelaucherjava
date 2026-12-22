# Minelaucherjava

Launcher de Minecraft Java para Android, focado em GPU Mali (alvo: Galaxy S21 FE 5G).

**Estado: esqueleto. Ainda não abre o jogo.**

## Mapa (app/src/main/java/dev/mauricio/mclauncher)
- `device/` detecta GPU e RAM
- `renderer/` escolhe o renderizador
- `instance/` versões, Java e argumentos da JVM
- `mods/` catálogo (Modrinth)
- `launch/` pipeline de inicialização
- `ui/` tela inicial

## Tarefas, nesta ordem (uma por vez)
1. Download da versão: manifest da Mojang, client.jar, libs e assets, conferindo SHA-1.
2. Runtime Java 8/17/21/25 compilado para Android arm64.
3. Ponte nativa (JNI): iniciar a JVM, LWJGL, Surface, áudio e toque.
4. Integrar MobileGlues, LTW, Krypton e Zink como bibliotecas/plugins.
5. Login Microsoft.
6. Instalar mods com dependências; Fabric/Forge.

As etapas 2 e 3 são as mais difíceis: **reaproveite** o PojavLauncher / Zalith em vez de escrever do zero.
Ao copiar código deles, confira a licença de cada parte e publique seu código conforme ela (GPL/LGPL).

## Regras para a IA
- Não apague interfaces; implemente-as.
- Cada tarefa só termina com o build do GitHub Actions verde.
- Não declare que algo funciona sem teste no aparelho.

## APK
Aba Actions > build > artefato `app-debug`.
