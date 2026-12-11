
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';
import 'package:ffmpeg_kit_flutter_new/ffmpeg_kit.dart';
import 'package:ffmpeg_kit_flutter_new/return_code.dart';

class VideoExporter {
  static const MethodChannel _channel =
      MethodChannel('km_shorts/render');

  // 24 FPS: menos fotogramas para gerar e exportar.
  static const int fps = 24;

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

    // Enviar apenas os dados do excerto selecionado.
    final selectedLyrics =
        (videoData['lyrics'] as List? ?? [])
            .where((item) {
              final time = (item['time'] as num).toDouble();
              return time >= 0 && time <= duration;
            })
            .toList();

    final dataJson = jsonEncode({
      ...videoData,
      'segmentDuration': duration,
      'lyrics': selectedLyrics,
    });

    try {
      // Renderizar apenas a duração selecionada.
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

      // O início e a duração são aplicados à entrada
      // de áudio, não à música completa.
      final command = [
        '-y',

        '-framerate $fps',
        '-start_number 0',
        '-i ${_quote(inputPattern)}',

        '-ss ${segmentStart.toStringAsFixed(3)}',
        '-t ${duration.toStringAsFixed(3)}',
        '-i ${_quote(audioPath)}',

        '-map 0:v:0',
        '-map 1:a:0',

        '-c:v libx264',
        '-preset ultrafast',
        '-crf 20',
        '-pix_fmt yuv420p',
        '-r $fps',

        '-c:a aac',
        '-b:a 192k',

        '-t ${duration.toStringAsFixed(3)}',
        '-shortest',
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
      if (await framesDirectory.exists()) {
        await framesDirectory.delete(recursive: true);
      }
    }
  }
}
