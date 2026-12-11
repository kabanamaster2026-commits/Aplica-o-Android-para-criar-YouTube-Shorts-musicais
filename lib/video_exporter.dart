
import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';
import 'package:ffmpeg_kit_flutter_new/ffmpeg_kit.dart';
import 'package:ffmpeg_kit_flutter_new/return_code.dart';

class ExportCancelledException implements Exception {
  const ExportCancelledException();

  @override
  String toString() => 'Exportação cancelada.';
}

class VideoExporter {
  static const MethodChannel _channel =
      MethodChannel('km_shorts/render');

  static const int fps = 20;

  static bool _cancelRequested = false;
  static bool _isExporting = false;

  static String _quote(String value) {
    return "'${value.replaceAll("'", "'\\''")}'";
  }

  static String _safeFileName(String value) {
    var result = value
        .replaceAll(RegExp(r'[\\/:*?"<>|]'), ' ')
        .replaceAll(RegExp(r'\s+'), ' ')
        .trim();

    result = result.replaceAll(RegExp(r'[. ]+$'), '');

    return result.isEmpty ? 'KM Shorts' : result;
  }

  static Future<void> cancel() async {
    _cancelRequested = true;

    try {
      await _channel.invokeMethod<bool>('cancelRendering');
    } catch (_) {}

    try {
      await FFmpegKit.cancel();
    } catch (_) {}
  }

  static void _checkCancelled() {
    if (_cancelRequested) {
      throw const ExportCancelledException();
    }
  }

  static Future<dynamic> _executeAsync(String command) async {
    final completer = Completer<dynamic>();

    try {
      FFmpegKit.executeAsync(
        command,
        (session) {
          if (!completer.isCompleted) {
            completer.complete(session);
          }
        },
      );
    } catch (e) {
      if (!completer.isCompleted) {
        completer.completeError(e);
      }
    }

    return completer.future;
  }

  static Future<bool> _supportsMediaCodec() async {
    try {
      final session = await FFmpegKit.execute(
        '-hide_banner -encoders',
      );

      final output = await session.getOutput() ?? '';

      return output.contains('h264_mediacodec');
    } catch (_) {
      return false;
    }
  }

  static Future<void> _encode({
    required String command,
    required File outputFile,
  }) async {
    _checkCancelled();

    final session = await _executeAsync(command);

    _checkCancelled();

    final returnCode = await session.getReturnCode();

    _checkCancelled();

    if (!ReturnCode.isSuccess(returnCode)) {
      final logs = await session.getOutput() ?? '';

      throw Exception(
        'Erro na codificação do vídeo:\n$logs',
      );
    }

    if (!await outputFile.exists() ||
        await outputFile.length() == 0) {
      throw Exception('O MP4 gerado está vazio.');
    }
  }

  static Future<File> export({
    required Map<String, dynamic> videoData,
    required String audioPath,
    required double segmentStart,
    required double segmentEnd,
    required String title,
    required String artist,
  }) async {
    if (_isExporting) {
      throw Exception('Já existe uma exportação em curso.');
    }

    if (!Platform.isAndroid) {
      throw Exception(
        'A exportação está disponível nesta versão Android.',
      );
    }

    if (!segmentStart.isFinite ||
        !segmentEnd.isFinite ||
        segmentStart < 0 ||
        segmentEnd <= segmentStart) {
      throw Exception('O excerto selecionado não é válido.');
    }

    final duration = segmentEnd - segmentStart;

    if (duration < 0.1) {
      throw Exception(
        'O excerto tem de ter pelo menos 0,1 segundos.',
      );
    }

    final audioFile = File(audioPath);

    if (!await audioFile.exists()) {
      throw Exception('O ficheiro de música não foi encontrado.');
    }

    _isExporting = true;
    _cancelRequested = false;

    Directory? framesDirectory;
    File? outputFile;

    try {
      _checkCancelled();

      final temporaryDirectory = await getTemporaryDirectory();

      framesDirectory = Directory(
        '${temporaryDirectory.path}/km_shorts_frames',
      );

      final safeTitle = _safeFileName(title);
      final safeArtist = _safeFileName(artist);

      final outputName =
          '$safeTitle - $safeArtist - lyrics.mp4';

      outputFile = File(
        '${temporaryDirectory.path}/$outputName',
      );

      if (await framesDirectory.exists()) {
        await framesDirectory.delete(recursive: true);
      }

      if (await outputFile.exists()) {
        await outputFile.delete();
      }

      await framesDirectory.create(recursive: true);

      _checkCancelled();

      // Filtrar as letras pertencentes ao excerto selecionado.
      // Os tempos das letras são relativos ao início do excerto.
      final selectedLyrics = <Map<String, dynamic>>[];

      final originalLyrics =
          videoData['lyrics'] as List? ?? [];

      for (final item in originalLyrics) {
        if (item is! Map) continue;

        final rawTime = item['time'];
        final rawText = item['text'];

        if (rawTime is! num || rawText == null) continue;

        final time = rawTime.toDouble();

        if (!time.isFinite || time < 0 || time > duration) {
          continue;
        }

        selectedLyrics.add({
          ...Map<String, dynamic>.from(item),
          'time': time,
          'text': rawText.toString(),
        });
      }

      selectedLyrics.sort(
        (a, b) => (a['time'] as double)
            .compareTo(b['time'] as double),
      );

      final dataJson = jsonEncode({
        ...videoData,
        'segmentDuration': duration,
        'lyrics': selectedLyrics,
      });

      _checkCancelled();

      // Gerar os fotogramas da animação.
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

      _checkCancelled();

      if (framesPath == null || framesPath.isEmpty) {
        throw Exception(
          'Não foi possível gerar os fotogramas.',
        );
      }

      final inputPattern = '$framesPath/frame_%06d.jpg';

      // O início do áudio corresponde exatamente ao início escolhido.
      final commonInput = [
        '-y',
        '-framerate $fps',
        '-start_number 0',
        '-i ${_quote(inputPattern)}',
        '-ss ${segmentStart.toStringAsFixed(3)}',
        '-t ${duration.toStringAsFixed(3)}',
        '-i ${_quote(audioPath)}',
        '-map 0:v:0',
        '-map 1:a:0',
      ];

      final commonOutput = [
        '-pix_fmt yuv420p',
        '-r $fps',
        '-c:a aac',
        '-b:a 160k',
        '-t ${duration.toStringAsFixed(3)}',
        '-shortest',
        '-movflags +faststart',
        _quote(outputFile.path),
      ];

      _checkCancelled();

      final hasMediaCodec = await _supportsMediaCodec();

      var hardwareSucceeded = false;

      // Primeiro tentar codificação por hardware.
      if (hasMediaCodec) {
        try {
          final hardwareCommand = [
            ...commonInput,
            '-c:v h264_mediacodec',
            '-b:v 8M',
            '-maxrate 10M',
            '-bufsize 16M',
            ...commonOutput,
          ].join(' ');

          await _encode(
            command: hardwareCommand,
            outputFile: outputFile,
          );

          hardwareSucceeded = true;
        } catch (_) {
          if (_cancelRequested) {
            throw const ExportCancelledException();
          }

          if (await outputFile.exists()) {
            await outputFile.delete();
          }
        }
      }

      _checkCancelled();

      // Se o hardware não funcionar, utilizar codificação por software.
      if (!hardwareSucceeded) {
        final softwareCommand = [
          ...commonInput,
          '-c:v libx264',
          '-preset ultrafast',
          '-crf 21',
          '-threads 0',
          ...commonOutput,
        ].join(' ');

        await _encode(
          command: softwareCommand,
          outputFile: outputFile,
        );
      }

      _checkCancelled();

      if (!await outputFile.exists() ||
          await outputFile.length() == 0) {
        throw Exception('Não foi possível criar o ficheiro MP4.');
      }

      return outputFile;
    } on PlatformException catch (e) {
      if (_cancelRequested || e.code == 'RENDER_CANCELLED') {
        throw const ExportCancelledException();
      }

      rethrow;
    } finally {
      if (framesDirectory != null &&
          await framesDirectory.exists()) {
        await framesDirectory.delete(recursive: true);
      }

      if (_cancelRequested &&
          outputFile != null &&
          await outputFile.exists()) {
        await outputFile.delete();
      }

      // Libertar sempre o estado da exportação,
      // mesmo que ocorra um erro durante a preparação.
      _isExporting = false;
    }
  }
}
