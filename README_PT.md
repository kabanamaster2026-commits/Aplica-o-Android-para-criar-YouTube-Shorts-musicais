# KM Shorts — editor nativo horizontal

Esta versão substitui a demonstração visual incompleta por um editor Android nativo em Kotlin + Jetpack Compose.

## Orientação e composição
- O editor abre em **horizontal (landscape)**.
- Preview vertical 9:16 à esquerda e ferramentas de edição à direita.
- O vídeo exportado mantém o formato vertical **1080 × 1920**, 30 fps, H.264 + AAC.
- A preview e a exportação usam o mesmo renderer para manter o aspeto alinhado.
- A capa surge dentro do disco circular desde o primeiro frame; ao fim de 1 segundo o disco e os metadados passam para o topo.
- O título no cabeçalho é reduzido automaticamente para caber numa linha; o artista fica por baixo.
- A capa também é usada como fundo ampliado, desfocado e escurecido, com movimento lento.
- As letras deslocam-se continuamente na vertical; a linha ativa recebe destaque progressivo.

## Funções incluídas
1. Importar música através do seletor de ficheiros Android.
2. Ler título, artista, álbum, duração e capa incorporada quando disponíveis.
3. Escolher uma capa alternativa da galeria.
4. Pesquisar letras no LRCLIB (`/api/get`, com fallback para `/api/search`).
5. Importar ficheiros LRC ou TXT e editar o texto/tempos.
6. Marcar manualmente o tempo de uma linha durante a reprodução.
7. Escolher início e fim do excerto, ouvir, pausar, procurar e voltar ao início.
8. Ver a preview sincronizada e ativar guias de zonas seguras (não exportadas).
9. Gerar MP4 vertical e abrir a partilha Android.

## Renderização
A exportação usa AndroidX Media3 Transformer com uma imagem-base de 1080 × 1920, uma `CanvasOverlay` animada e uma faixa de áudio cortada ao excerto escolhido. Não grava o ecrã nem inclui botões ou controlos da aplicação no MP4.

## Instalação
O ZIP contém a pasta `km_native_patch/`. Extrair o seu conteúdo para a raiz do repositório na branch `native-kotlin-compose`, mantendo os caminhos. Não substituir nem alterar a branch `main`.

## Nota de validação
O código foi preparado para ser compilado pelo GitHub Actions. A compilação e a exportação em dispositivos reais ainda têm de ser confirmadas no workflow e testadas no telemóvel. Não considerar o APK validado antes de o workflow terminar com sucesso e de ser feita uma exportação de teste.
