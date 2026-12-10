# KM Shorts Native — Export Stage 2

Branch alvo: `native-kotlin-compose`

Esta etapa adiciona:
- `export/AudioProcessor.kt`: deteta a faixa de áudio e recolhe MIME, duração, sample rate e canais.
- `export/VideoExporter.kt`: define o contrato de exportação e valida o intervalo e destino.

**Limitação explícita:** esta etapa ainda não codifica H.264/AAC, não faz muxagem e não cria MP4. O método export retorna `NotReady` deliberadamente para impedir a criação de um falso ficheiro de saída. O próximo passo é integrar o pipeline MediaCodec/EGL e transcodificação de áudio, depois ligar o botão na UI.
