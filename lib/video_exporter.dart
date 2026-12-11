
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';
import 'package:ffmpeg_kit_flutter_new/ffmpeg_kit.dart';
import 'package:ffmpeg_kit_flutter_new/return_code.dart';

class VideoExporter {
  static const MethodChannel _channel =
      MethodChannel('km_shorts/render');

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
      throw Exception('A exportação está disponível nesta versão Android.');
    }

    final duration = segmentEnd - segmentStart;

    if (duration <= 0) {
      throw Exception('O excerto de música não é válido.');
    }

    if (!await File(audioPath).exists()) {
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

    final dataJson = jsonEncode({
      ...videoData,
      'segmentDuration': duration,
    });

    try {
      final framesPath = await _channel.invokeMethod<String>(
        'renderFrames',
        {
          'dataJson': dataJson,
          'duration': duration,
          'fps': 30,
          'outputDir': framesDirectory.path,
        },
      );

      if (framesPath == null || framesPath.isEmpty) {
        throw Exception('Não foi possível gerar as imagens do vídeo.');
      }

      final inputPattern = '$framesPath/frame_%06d.jpg';

      final command = [
        '-y',
        '-framerate 30',
        '-start_number 0',
        '-i ${_quote(inputPattern)}',
        '-ss ${segmentStart.toStringAsFixed(3)}',
        '-t ${duration.toStringAsFixed(3)}',
        '-i ${_quote(audioPath)}',
        '-map 0:v:0',
        '-map 1:a:0',
        '-c:v libx264',
        '-preset ultrafast',
        '-crf 18',
        '-pix_fmt yuv420p',
        '-r 30',
        '-c:a aac',
        '-b:a 192k',
        '-shortest',
        _quote(outputFile.path),
      ].join(' ');

      final session = await FFmpegKit.execute(command);
      final returnCode = await session.getReturnCode();

      if (!ReturnCode.isSuccess(returnCode)) {
        final logs = await session.getOutput();
        throw Exception(
          'O FFmpeg não conseguiu criar o vídeo. $logs',
        );
      }

      if (!await outputFile.exists() ||
          await outputFile.length() == 0) {
        throw Exception('O ficheiro MP4 ficou vazio.');
      }

      return outputFile;
    } finally {
      if (await framesDirectory.exists()) {
        await framesDirectory.delete(recursive: true);
      }
    }
  }
}
