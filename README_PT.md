# KM Shorts — primeira etapa nativa

Este pacote substitui a camada Android/Flutter por uma base Android nativa em Kotlin + Jetpack Compose e apresenta uma simulação visual inicial.

## O que já está nesta etapa
- Pré-visualização vertical 9:16.
- Capa circular dentro do disco desde o primeiro instante.
- O mesmo disco desloca-se do centro para o topo após 1 segundo.
- Título/artista passam da composição central para o cabeçalho superior.
- A capa escolhida é também usada como fundo ampliado, desfocado e escurecido.
- Letra demonstrativa e barra de progresso.
- Escolha de uma imagem da galeria e controlos de reproduzir/pausar/reiniciar a simulação.

## O que ainda NÃO está nesta etapa
- Importação/reprodução da música.
- Leitura de metadados.
- Pesquisa/importação de letras sincronizadas.
- Exportação MP4 1080x1920.

Essas funções serão portadas depois de validar a base e a composição visual.

## Ficheiros incluídos
Copiar os ficheiros mantendo exatamente os caminhos:
- android/settings.gradle.kts
- android/build.gradle.kts
- android/gradle.properties
- android/gradle/wrapper/gradle-wrapper.properties
- android/app/build.gradle.kts
- android/app/src/main/AndroidManifest.xml
- android/app/src/main/kotlin/com/kabanamaster/km_shorts/km_shorts/MainActivity.kt

O ficheiro `assets/shorts_preview.html` original não é alterado. A branch `main` também não é alterada.

## Ferramentas
- Android Gradle Plugin 9.3.1
- Gradle 9.5.0
- Kotlin Compose plugin 2.4.20
- Compose BOM 2026.12.00
- JDK 17
- compileSdk 37

É necessário ter o Android SDK API 37 instalado no ambiente de compilação.
