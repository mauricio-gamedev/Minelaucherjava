# Estado atual do projeto

**Branch:** `feature/mojang-version-download`
**Tarefa do README:** 1 — download da versão.
**Último commit de interface:** `4eed6cc` (mensagem de conclusão esclarecida).
**Teste no aparelho:** o usuário confirmou no Galaxy S21 FE 5G que o botão concluiu a operação; o screenshot mostra a mensagem de sucesso, GPU Mali-G78, RAM 5289 MB e heap sugerido de 1851 MB.
**CI do commit de auditoria:** run #21, concluído com sucesso; `:app:testDebugUnitTest` e `:app:assembleDebug` passaram. APK `app-debug` gerado no artefato [run #21](https://github.com/mauricio-gamedev/Minelaucherjava/actions/runs/51030487917).

## O que o botão faz

O botão chama `DownloadVersionStep` com a versão `1.21.4`. A etapa usa `MojangVersionInstaller` e o transporte padrão é `HttpURLConnection` com HTTPS, redirects permitidos apenas enquanto a URL final continuar em HTTPS, timeout de conexão de 15 s e leitura de 60 s.

O fluxo de rede é real; não há delay artificial nem respostas fixas no código de produção. Os testes unitários injetam respostas em memória para que o teste não dependa da internet.

## URLs acessadas

- Manifesto oficial v2: `https://piston-meta.mojang.com/mc/game/version_manifest_v2.json`.
- JSON de `1.21.4`: URL do campo `url` da entrada cujo `id` é `1.21.4` no manifesto; SHA-1 conferido com o campo `sha1` da mesma entrada.
- Client JAR: URL do campo `downloads.client.url` do JSON da versão.
- Bibliotecas comuns: URL de cada `downloads.artifact.url`. Quando ausente, o código compõe a URL usando `library.url` ou a base `https://libraries.minecraft.net/` mais o caminho Maven.
- Índice de assets: URL do campo `assetIndex.url`.
- Objetos de assets: `https://resources.download.minecraft.net/<dois-primeiros-caracteres-do-sha1>/<sha1-completo>`.

As URLs da versão, do client, das bibliotecas e do índice não são fixadas no app: são obtidas dos metadados oficiais recebidos a cada instalação.

## Arquivos e integridade

Diretório-base: `File(filesDir, "minecraft")`, dentro do armazenamento privado do app (`/data/user/0/dev.mauricio.mclauncher/files/minecraft` em uma instalação Android padrão).

Estrutura produzida pela etapa:
- `versions/1.21.4/1.21.4.json`
- `versions/1.21.4/1.21.4.jar`
- `libraries/<caminho informado nos metadados>`
- `assets/indexes/<id-do-índice>.json`
- `assets/objects/<prefixo-sha1>/<sha1>`

O código verifica SHA-1 do JSON da versão, client JAR, artifacts comuns das bibliotecas, índice de assets e cada objeto de asset. Quando o metadado fornece tamanho, ele também confere o tamanho. Um arquivo já existente só é reutilizado depois de conferir novamente o SHA-1 (e o tamanho quando disponível). Novos arquivos passam por `.part`; só são promovidos ao nome final após validação. O manifesto principal não possui um SHA-1 próprio no endpoint e, portanto, não recebe essa verificação.

## Limites confirmados

- **Bibliotecas comuns:** baixadas de acordo com as regras de plataforma do JSON, com verificação de SHA-1.
- **Assets:** o código baixa o índice e os objetos únicos listados nele, com verificação de SHA-1. Arquivos íntegros já presentes no cache são reutilizados.
- **Natives:** ainda não são baixados. O código não seleciona `downloads.classifiers`, não processa `natives` do JSON e não extrai JARs nativos. Essa ausência é explícita no código atual; a mensagem de conclusão agora também informa que os natives Android continuam pendentes.
- **Runtime Java:** não é baixado ou preparado nesta tarefa.
- **Execução do jogo:** ainda não implementada. O botão apenas conclui a etapa de download da versão.

O screenshot confirma a conclusão da operação na interface, mas não apresenta listagem dos arquivos nem captura do tráfego; a presença e o conteúdo exato de cada arquivo no aparelho não foram inspecionados diretamente.

## Diagnóstico preservado

A tela continua usando `DeviceProfile.detect()` para detectar GPU e RAM e `RendererSelector.candidates()` para apresentar os renderizadores. Para GPU Mali, a lista continua sendo `MobileGlues, LTW, Krypton Wrapper`. Os arquivos `DeviceProfile.kt` e `Renderer.kt` não foram alterados.

## Validação e decisões

- O teste de integração da etapa e os testes do instalador usam respostas simuladas em memória; isso não simula a execução de produção.
- O CI anterior ao ajuste de texto passou em `:app:testDebugUnitTest` e `:app:assembleDebug`; aguardar o resultado do run acionado pelo commit atual.
- Nenhuma nova tela foi criada.
- Nenhuma alteração foi feita em `main`; não foi feito merge.
