# KM Shorts — Native Android (Kotlin + Jetpack Compose)

Este projeto é uma nova base Android nativa. Não usa Flutter nem WebView.

## Incluído nesta primeira base
- Interface escura em Jetpack Compose.
- Importação de áudio, capa e ficheiros LRC/TXT através do seletor nativo Android.
- Leitura de metadados básicos da música.
- Reprodução e procura temporal com AndroidX Media3 / ExoPlayer.
- Pesquisa de letras no LRCLIB.
- Editor de texto de letras e leitura de timestamps LRC.
- Pré-visualização vertical 9:16 com capa desfocada/escurecida, disco animado e letra sincronizada com a posição do áudio.
- Controlos iniciais de tamanho/posição da letra, blur, escurecimento, espaçamento e realce.
- Controlos de excerto.

## Ainda não concluído nesta versão
O renderizador MP4 nativo 1080×1920 (com composição gráfica, sincronização final, cartão de encerramento, codificação H.264/AAC e partilha) ainda não está implementado. O botão de exportação está deliberadamente desativado: não apresenta uma exportação falsa nem um ficheiro inválido. Esta é a primeira base funcional do editor, não uma versão final pronta para publicar.

## Abrir e compilar
1. Descomprimir o ZIP.
2. Abrir a pasta `KMShortsNative` no Android Studio.
3. Usar JDK 17 e instalar Android SDK Platform 35.
4. Aguardar a sincronização Gradle e executar em dispositivo Android 8.0 ou superior.

Versões de dependências fixadas no Gradle para tornar a base reproduzível. A compilação ainda deve ser validada no Android Studio com SDK instalado.
