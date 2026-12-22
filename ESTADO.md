# Estado do projeto

**Tarefa atual:** 1 (download da versão)
**Build:** CI verde para o código do botão no commit `ad1ba00`; `:app:testDebugUnitTest` e `:app:assembleDebug` passaram. Os commits seguintes alteraram apenas este arquivo de estado.
**Testado no aparelho:** somente a tela de diagnóstico (Mali-G78, RAM 5289 MB, heap 1851 MB). O novo botão ainda não foi validado no S21 FE.

## Implementado

- Detecção de GPU e RAM no S21 FE 5G.
- Leitura do manifesto v2 da Mojang e do JSON da versão.
- Download do client JAR, bibliotecas comuns e assets com verificação de SHA-1.
- Arquivos temporários `.part`, promoção após validação e reaproveitamento de arquivos íntegros.
- `DownloadVersionStep` integrado à `MainActivity` por botão para Minecraft 1.21.4.
- Download executado em `ExecutorService`, fora da thread principal.
- Progresso apresentado na interface por `Handler` da thread principal.
- Falhas apresentadas na interface com a mensagem da exceção.
- Teste automatizado de `DownloadVersionStep` com progresso e respostas de rede simuladas.

## Validação pendente

- GitHub Actions para a integração do botão e do teste recém-adicionado.
- Teste do botão e do download real no Galaxy S21 FE 5G.
- Classificadores nativos das bibliotecas: a etapa atual baixa bibliotecas comuns; os classificadores nativos ficam para a integração nativa/runtime.

## Decisões

- Kotlin e widgets nativos do Android, sem adicionar biblioteca de interface.
- `ExecutorService` para rede/disco e `Handler` para atualizações de UI.
- Arquivos do jogo armazenados no diretório privado `filesDir/minecraft`.
- Nenhuma alteração feita em `main`; não foi feito merge.
