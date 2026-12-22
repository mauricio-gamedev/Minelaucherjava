# Estado atual do projeto

**Branch:** feature/mojang-version-download  
**Tarefa concluída anteriormente:** download da versão Mojang, com validação SHA-1.  
**Estado atual:** ponte JNI mínima integrada ao build ARM64; inicialização da JVM e execução do jogo continuam indisponíveis.  
**Aparelho alvo:** Galaxy S21 FE 5G, ABI arm64-v8a.

## Build nativo

- `app/src/main/cpp/CMakeLists.txt` compila o código nativo existente.
- `app/src/main/cpp/jvm_bridge.cpp` exporta a função JNI que soma dois inteiros.
- `app/build.gradle.kts` fixa NDK `27.2.12479018`, CMake `3.22.1` e integra o caminho do CMake com o Android Gradle Plugin.
- O build produz e empacota `libjvm_bridge.so` para `arm64-v8a`; o binário é gerado no build, não versionado como arquivo .so.
- `NativeBridge.kt` carrega a biblioteca e expõe `add(left, right)`.
- A MainActivity executa `add(19, 23)` ao abrir e mostra o resultado ou o erro na área de diagnóstico.
- `NativeBridgeInstrumentedTest` carrega a biblioteca empacotada e verifica que a chamada retorna 42.
- O workflow compila também o APK de instrumentação. A execução do teste instrumentado no aparelho físico ainda está pendente.

## Verificação nativa anterior à integração Gradle

O GitHub Actions run #28 compilou o CMake diretamente com NDK `27.2.12479018`, ABI `arm64-v8a`, plataforma Android 26 e CMake `3.22.1`.

O arquivo gerado passou na verificação de existência/tamanho e o `llvm-readelf` confirmou:

`Machine: AArch64`

Esse run comprovou a compilação isolada da biblioteca antes de adicionar `externalNativeBuild` ao Gradle. O run de CI da integração Gradle é acompanhado separadamente.

## Fonte escolhida do JRE 21 Android ARM64

Release upstream: https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/tag/download_jre21

Arquivo:
https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz

- Tamanho exato: 28.675.516 bytes.
- SHA-1 calculado do arquivo baixado no GitHub Actions: `524b8e71aa39dbceedfa4c24149886607aa19387`.
- SHA-256 publicado pelo GitHub Release e conferido pelo Actions: `8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe`.
- O repositório upstream documenta builds OpenJDK 17/21 para Android AArch64, baseados no projeto Java for Android/PojavLauncher.

A fonte foi selecionada e os hashes foram verificados. O app ainda NÃO baixa, extrai ou instala esse arquivo. O JRE não está no repositório nem no APK. O downloader futuro deverá usar HTTPS, arquivo temporário `.part`, validar tamanho e hashes antes de promover o arquivo e extrair para o armazenamento privado do app com proteção contra path traversal.

## Inicialização da JVM

- `JNI_CreateJavaVM` ainda não está implementado.
- A biblioteca `libjvm.so` do JRE externo ainda não foi baixada nem instalada pelo app.
- Nenhuma JVM é iniciada pelo teste atual; ele valida apenas o carregamento do bridge JNI e a chamada nativa trivial.
- O teste de classe Java trivial dentro de uma JVM JRE 21 no Galaxy S21 FE ainda não foi executado.
- Não declarar Minecraft executável até o runtime, natives, renderizador e inicialização da JVM serem integrados e testados no aparelho.

## Renderizadores

- Nenhum binário de renderer está empacotado.
- MobileGlues e LTW têm SONAMEs conhecidos nas respectivas documentações, mas seus binários não estão presentes.
- O SONAME Android ARM64 do Krypton Wrapper permanece não confirmado; nenhum nome de biblioteca foi inventado.
- Zink também não possui binário configurado neste projeto.
- `RendererSelector.candidates()` indica apenas ordem de preferência; `diagnostics()` continua marcando os renderizadores sem binário como indisponíveis.
- Nenhum renderer é carregado ou inicializado.

## Downloader e permissões

O botão chama `DownloadVersionStep` para Minecraft 1.21.4. O instalador usa HTTPS, verifica SHA-1 dos metadados, client JAR, libraries comuns e assets, e guarda os arquivos em `filesDir/minecraft`.

O instalador ainda não baixa classifiers/natives do jogo nem instala o JRE.

AndroidManifest.xml declara `android.permission.INTERNET`. Não são necessárias permissões de armazenamento compartilhado porque os arquivos atuais são gravados no armazenamento privado do aplicativo.

## GitHub Actions

O workflow instala NDK `27.2.12479018` e CMake `3.22.1`, executa separadamente:

- `gradle :app:testDebugUnitTest --no-daemon`
- `gradle :app:assembleDebug --no-daemon`
- `gradle :app:assembleDebugAndroidTest --no-daemon`

Depois verifica se `libjvm_bridge.so` está dentro do APK e envia o APK principal e o APK instrumentado como artifacts distintos.

## Teste pendente no Galaxy S21 FE

Depois de baixar os dois artifacts do Actions e instalar ambos no aparelho, executar:

```sh
adb install -r app-debug.apk
adb install -r app-debug-androidTest.apk
adb shell am instrument -w -r \
  -e class dev.mauricio.mclauncher.NativeBridgeInstrumentedTest \
  dev.mauricio.mclauncher.test/androidx.test.runner.AndroidJUnitRunner
```

O teste instrumentado ainda não foi executado no aparelho físico. A tela principal também apresenta o resultado do smoke test JNI ao iniciar o app.

## Limites desta etapa

- Nenhuma chamada a `JNI_CreateJavaVM` foi adicionada.
- Nenhum JRE ou renderer externo foi copiado para o projeto.
- Nenhuma biblioteca Krypton com SONAME presumido foi adicionada.
- Nenhuma alteração foi feita em `main`; não foi feito merge.
