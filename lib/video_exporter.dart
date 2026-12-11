
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';
import 'package:ffmpeg_kit_flutter_new/ffmpeg_kit.dart';
import 'package:ffmpeg_kit_flutter_new/return_code.dart';

class VideoExporter {
  static const MethodChannel _channel =
      MethodChannel('km_shorts/render');

  // 20 FPS: reduz o número de imagens sem comprometer
  // significativamente a fluidez das letras e animações.
  static const int fps = 20;

  static String _quote(String value) {
    return "'${value.replaceAll("'", "'\\''")}'";
  }

  static Future<File> export({
    required Map<String, dynamic> videoData,
    required String audioPath,
    required double segmentStart,
    required double segmentEnd,
  }) async {
    if (!Platform.isAndroid) {
      throw Exception(
        'A exportação está disponível nesta versão Android.',
      );
    }

    final duration = segmentEnd - segmentStart;

    if (duration <= 0) {
      throw Exception('O excerto selecionado não é válido.');
    }

    final audioFile = File(audioPath);

    if (!await audioFile.exists()) {
      throw Exception('O ficheiro de música não foi encontrado.');
    }

    final temporaryDirectory = await getTemporaryDirectory();

    final framesDirectory = Directory(
      '${temporaryDirectory.path}/km_shorts_frames',
    );

    final outputFile = File(
      '${temporaryDirectory.path}/KM_Shorts_${DateTime.now().millisecondsSinceEpoch}.mp4',
    );

    if (await framesDirectory.exists()) {
      await framesDirectory.delete(recursive: true);
    }

    await framesDirectory.create(recursive: true);

    // Enviar apenas as letras que pertencem ao excerto.
    // Os tempos já são relativos ao início do excerto.
    final selectedLyrics =
        (videoData['lyrics'] as List? ?? [])
            .where((item) {
              final time = (item['time'] as num).toDouble();
              return time >= 0 && time <= duration;
            })
            .toList();

    // A pré-visualização recebe apenas a duração selecionada.
    final dataJson = jsonEncode({
      ...videoData,
      'segmentDuration': duration,
      'lyrics': selectedLyrics,
    });

    try {
      // Gerar imagens apenas durante a duração do excerto.
      final framesPath =
          await _channel.invokeMethod<String>(
        'renderFrames',
        {
          'dataJson': dataJson,
          'duration': duration,
          'fps': fps,
          'outputDir': framesDirectory.path,
        },
      );

      if (framesPath == null || framesPath.isEmpty) {
        throw Exception(
          'Não foi possível gerar os fotogramas.',
        );
      }

      final inputPattern = '$framesPath/frame_%06d.jpg';

      // O FFmpeg procura diretamente o início do excerto.
      // A música completa não é convertida para vídeo.
      final command = [
        '-y',

        // Sequência de imagens da animação.
        '-framerate $fps',
        '-start_number 0',
        '-i ${_quote(inputPattern)}',

        // Ler apenas o intervalo de áudio selecionado.
        '-ss ${segmentStart.toStringAsFixed(3)}',
        '-t ${duration.toStringAsFixed(3)}',
        '-i ${_quote(audioPath)}',

        // Associar vídeo e áudio.
        '-map 0:v:0',
        '-map 1:a:0',

        // Vídeo vertical Full HD.
        '-c:v libx264',
        '-preset ultrafast',
        '-crf 21',
        '-pix_fmt yuv420p',
        '-r $fps',

        // Áudio.
        '-c:a aac',
        '-b:a 160k',

        // Garantir que o resultado termina no fim do excerto.
        '-t ${duration.toStringAsFixed(3)}',
        '-shortest',

        // Preparar o MP4 para reprodução e partilha.
        '-movflags +faststart',

        _quote(outputFile.path),
      ].join(' ');

      final session = await FFmpegKit.execute(command);
      final returnCode = await session.getReturnCode();

      if (!ReturnCode.isSuccess(returnCode)) {
        final logs = await session.getOutput();

        throw Exception(
          'Erro na criação do MP4: $logs',
        );
      }

      if (!await outputFile.exists() ||
          await outputFile.length() == 0) {
        throw Exception('O MP4 gerado está vazio.');
      }

      return outputFile;
    } finally {
      // Libertar as imagens temporárias depois da exportação.
      if (await framesDirectory.exists()) {
        await framesDirectory.delete(recursive: true);
      }
    }
  }
}
