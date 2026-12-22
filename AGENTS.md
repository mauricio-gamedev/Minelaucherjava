# Regras obrigatórias para a IA

## Antes de alterar
1. Leia este arquivo, `README.md`, `ESTADO.md` e os arquivos que vai mudar, na versão atual do repositório.
2. Trabalhe em UMA tarefa do README por vez, na ordem.
3. Diga o plano curto e quais arquivos vai tocar. Se faltar informação, pergunte.

## Proibido
- Inventar API, biblioteca, versão, URL ou hash. Confirme na fonte oficial.
- Dizer que compilou, testou ou funciona sem prova (build verde ou log do aparelho).
- Apagar ou enfraquecer testes, validações ou interfaces para o build passar.
- Deixar código falso: `TODO` que finge sucesso, `catch` vazio, retorno fixo.
- Reescrever o que não faz parte da tarefa.
- Colocar token, senha ou chave no repositório ou nos logs.
- Copiar código sem conferir a licença e registrar a origem.

## Lógica do launcher
- Ordem: ler JSON da versão > baixar > conferir SHA-1 > preparar Java > preparar renderizador > iniciar JVM.
- Uma etapa só começa se a anterior terminou. Falha lança exceção com mensagem clara; o `LaunchPipeline` para.
- Download: gravar em `.part`, conferir SHA-1 e só então renomear. Arquivo válido não é baixado de novo.
- Java: usar o `javaVersion` do JSON da Mojang. `Instance.javaVersion` é só estimativa; `null` não vira chute.
- Renderizador: seguir a ordem de `Instance.renderers()`. Trocar para o próximo só após falha registrada, sem repetir em ciclo.
- Memória: `-Xmx` vem de `DeviceProfile.heapMb`.
- Rede, disco e descompactação nunca na thread principal.
- Ao extrair zip, rejeitar caminhos que saiam da pasta de destino.
- Mods: versão e loader devem bater; resolver dependências sem repetir nem entrar em ciclo.

## Aparelho alvo
Galaxy S21 FE 5G, arm64, sem PC. Existe variante Mali e Adreno: detectar, nunca presumir.
Não dizer que algo está otimizado sem medir FPS, stutter, RAM e temperatura antes e depois.

## Ao terminar
- Toda lógica nova ganha teste.
- Espere o GitHub Actions. Se falhar, leia o erro e corrija a causa.
- Atualize `ESTADO.md`.
- Informe: o que mudou, o que foi testado e o que NÃO foi.
- Depois de 2 tentativas falhas no mesmo erro, pare e explique.
