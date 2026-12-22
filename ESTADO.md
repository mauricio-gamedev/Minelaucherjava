# Estado atual do projeto

**Branch:** feature/mojang-version-download
**Tarefa do README:** 1 — download da versão.
**Milestone 4:** bloqueado; ainda não existe runtime Java Android nem inicialização nativa.
**Última auditoria:** as correções atuais tornam o diagnóstico honesto sobre os renderizadores não empacotados.
**Teste em aparelho:** o download já foi confirmado pelo usuário no Galaxy S21 FE 5G. O teste de JVM/JNI ainda NÃO foi executado no aparelho.

## Estado do NDK / CMake / JNI

- app/build.gradle.kts ainda não declara ndkVersion, externalNativeBuild ou caminho de CMake.
- Não existe app/src/main/cpp/CMakeLists.txt.
- Não existe jvm_bridge.cpp nem launcher_bridge.cpp.
- Não existe módulo JNI implementado.
- Nenhuma chamada a JNI_CreateJavaVM, dlopen(libjvm.so) ou JLI_Launch está integrada ao projeto.

## Runtime Java 21

- Não existe JRE 21 Android ARM64 dentro do repositório ou instalado pelo launcher.
- Não existe libjvm.so fornecida pelo projeto.
- Não existe gerenciador de runtime para baixar, validar, extrair e preparar JRE 21.
- Minecraft 1.21.4 exige Java 21; a execução do jogo permanece indisponível até a integração de runtime Android compatível e sua prova no S21 FE.

## Renderizadores

- Nenhum binário renderer está empacotado no projeto.
- Não há app/src/main/jniLibs/arm64-v8a/ nem .so de MobileGlues, LTW, Krypton ou Zink.
- MobileGlues e LTW têm nomes de biblioteca conhecidos pelas respectivas documentações (libmobileglues.so, libltw.so), mas esses binários não foram compilados nem adicionados.
- O SONAME Android ARM64 do Krypton Wrapper não foi confirmado; o código não adivinha o nome.
- RendererSelector.candidates() representa somente ordem de preferência, não disponibilidade.
- RendererSelector.diagnostics() verifica a presença de arquivos não vazios no nativeLibraryDir. Presença não significa ABI validada nem inicialização bem-sucedida.
- Para Mali, a ordem de preferência continua MobileGlues, LTW e Krypton Wrapper. O diagnóstico apresenta cada um como indisponível quando falta o binário ou o SONAME.
- Nenhum renderer é carregado ou inicializado nesta etapa.

## Diagnóstico na MainActivity

A área de diagnóstico mostra GPU, RAM, heap, estado indisponível do JRE 21/JVM, estado de integração nativa e o estado dos binários de renderer. Ela não afirma que qualquer renderer esteja carregado.

## Downloader da versão

O botão chama DownloadVersionStep para Minecraft 1.21.4. O transporte de produção usa HTTPS real, valida SHA-1 do JSON de versão, client JAR, libraries comuns, índice e objetos de assets, e armazena os arquivos em filesDir/minecraft.

O instalador ainda não baixa classifiers/natives nem prepara runtime Java.

## Permissões Android

AndroidManifest.xml declara android.permission.INTERNET. Não são necessárias permissões de armazenamento compartilhado para o downloader atual, pois os arquivos são gravados no armazenamento privado do aplicativo em filesDir.

## Testes e validação

- RendererAvailabilityTest foi adicionado primeiro e o run #23 falhou como esperado porque a API de diagnóstico ainda não existia naquele commit.
- A implementação foi adicionada depois para satisfazer esse teste; aguardar o CI do commit atual.
- O critério para avançar continua sendo um teste real de inicialização de JVM/runtime Android no Galaxy S21 FE, com classe Java trivial e log mostrado na tela. Esse teste não foi executado.
- Não declarar Minecraft executável até o runtime e a ponte nativa serem validados no aparelho.

## Limites e decisões

- Não foi criado placeholder de .so.
- Não foi escolhido ou empacotado um JRE externo nesta correção.
- Nenhuma nova tela separada foi criada; apenas o bloco de diagnóstico existente foi corrigido.
- DeviceProfile.kt permanece inalterado.
- Nenhuma alteração foi feita em main; não foi feito merge.