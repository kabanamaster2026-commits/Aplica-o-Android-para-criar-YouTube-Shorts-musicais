
import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:ui' show FontFeature;

import 'package:flutter/material.dart';
import 'package:file_picker/file_picker.dart';
import 'package:image_picker/image_picker.dart';
import 'package:just_audio/just_audio.dart';
import 'package:audio_metadata_reader/audio_metadata_reader.dart';
import 'package:http/http.dart' as http;
import 'package:webview_flutter/webview_flutter.dart';
import 'package:share_plus/share_plus.dart';

import 'video_exporter.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const KMShortsApp());
}

class KMShortsApp extends StatelessWidget {
  const KMShortsApp({super.key});

  static const Color background = Color(0xFF08080D);
  static const Color surface = Color(0xFF13131D);
  static const Color accent = Color(0xFFB879FF);

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'KM Shorts',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        brightness: Brightness.dark,
        scaffoldBackgroundColor: background,
        colorScheme: ColorScheme.fromSeed(
          seedColor: accent,
          brightness: Brightness.dark,
          surface: surface,
        ),
        useMaterial3: true,
        fontFamily: 'Roboto',
        inputDecorationTheme: InputDecorationTheme(
          filled: true,
          fillColor: const Color(0xFF1A1924),
          hintStyle: const TextStyle(color: Colors.white38),
          labelStyle: const TextStyle(color: Colors.white60),
          border: OutlineInputBorder(
            borderRadius: BorderRadius.circular(14),
            borderSide: BorderSide.none,
          ),
          enabledBorder: OutlineInputBorder(
            borderRadius: BorderRadius.circular(14),
            borderSide: const BorderSide(color: Colors.white10),
          ),
          focusedBorder: OutlineInputBorder(
            borderRadius: BorderRadius.circular(14),
            borderSide: const BorderSide(color: accent, width: 1.3),
          ),
          contentPadding: const EdgeInsets.symmetric(
            horizontal: 16,
            vertical: 16,
          ),
        ),
      ),
      home: const EditorScreen(),
    );
  }
}

class EditorScreen extends StatefulWidget {
  const EditorScreen({super.key});

  @override
  State<EditorScreen> createState() => _EditorScreenState();
}

class _EditorScreenState extends State<EditorScreen> {
  final AudioPlayer player = AudioPlayer();
  final ImagePicker imagePicker = ImagePicker();

  final titleController = TextEditingController();
  final artistController = TextEditingController();
  final lyricsController = TextEditingController();

  final startTimeController =
      TextEditingController(text: '00:00.000');
  final endTimeController =
      TextEditingController(text: '00:00.000');

  late final WebViewController webController;

  StreamSubscription<Duration>? positionSubscription;
  StreamSubscription<PlayerState>? playerStateSubscription;

  String? audioPath;
  String? imagePath;
  String? imageData;

  String audioName = 'Escolhe uma música';
  String albumName = '';

  String lyricsStatus = 'Ainda não foi pesquisada nenhuma letra.';

  double segmentStart = 0;
  double segmentEnd = 1;
  double currentPosition = 0;

  bool isPlaying = false;
  bool isLoading = false;
  bool isExporting = false;
  bool webReady = false;
  bool hasSyncedLyrics = false;

  static const Color accent = Color(0xFFB879FF);
  static const Color background = Color(0xFF08080D);
  static const Color panel = Color(0xFF14141E);
  static const Color muted = Color(0xFF92909F);

  @override
  void initState() {
    super.initState();

    webController = WebViewController();
    _initializeWebView();

    positionSubscription = player.positionStream.listen(
      _onPositionChanged,
    );

    playerStateSubscription = player.playerStateStream.listen(
      (state) {
        if (!mounted) return;

        setState(() {
          isPlaying = state.playing;
        });

        _syncPlayback();
      },
    );

    lyricsController.addListener(_syncPreview);
    titleController.addListener(_syncPreview);
    artistController.addListener(_syncPreview);
  }

  Future<void> _initializeWebView() async {
    try {
      await webController.setJavaScriptMode(
        JavaScriptMode.unrestricted,
      );

      await webController.setBackgroundColor(background);

      await webController.setNavigationDelegate(
        NavigationDelegate(
          onPageFinished: (url) {
            webReady = true;
            _syncPreview();
            _syncPlayback();
          },
        ),
      );

      await webController.loadFlutterAsset(
        'assets/shorts_preview.html',
      );
    } catch (e) {
      if (mounted) {
        showMessage(
          'Não foi possível carregar a pré-visualização: $e',
        );
      }
    }
  }

  // FORMATAÇÃO DOS TEMPOS

  String formatSeconds(double seconds) {
    final totalMilliseconds = (seconds * 1000)
        .round()
        .clamp(0, 86400000);

    final minutes = totalMilliseconds ~/ 60000;
    final remainingAfterMinutes = totalMilliseconds % 60000;
    final wholeSeconds = remainingAfterMinutes ~/ 1000;
    final milliseconds = remainingAfterMinutes % 1000;

    return '${minutes.toString().padLeft(2, '0')}:'
        '${wholeSeconds.toString().padLeft(2, '0')}.'
        '${milliseconds.toString().padLeft(3, '0')}';
  }

  double? _parseTime(String value) {
    final input = value.trim();

    final match = RegExp(
      r'^(\d{1,3}):([0-5]\d)(?:\.(\d{1,3}))?$',
    ).firstMatch(input);

    if (match == null) return null;

    final minutes = int.tryParse(match.group(1)!);
    final seconds = int.tryParse(match.group(2)!);

    final fraction = (match.group(3) ?? '0')
        .padRight(3, '0')
        .substring(0, 3);

    final milliseconds = int.tryParse(fraction);

    if (minutes == null ||
        seconds == null ||
        milliseconds == null) {
      return null;
    }

    return minutes * 60 + seconds + milliseconds / 1000;
  }

  void _updateTimeFields() {
    startTimeController.text = formatSeconds(segmentStart);
    endTimeController.text = formatSeconds(segmentEnd);
  }

  Future<void> _applySegmentFields() async {
    if (audioPath == null) {
      showMessage('Importa primeiro uma música.');
      return;
    }

    final newStart = _parseTime(startTimeController.text);
    final newEnd = _parseTime(endTimeController.text);

    if (newStart == null || newEnd == null) {
      showMessage(
        'Usa o formato 00:00.000 para indicar os tempos.',
      );
      _updateTimeFields();
      return;
    }

    final duration =
        player.duration?.inMilliseconds.toDouble() ?? 0;
    final maxDuration = duration / 1000;

    if (newStart < 0 ||
        newEnd > maxDuration ||
        newStart >= newEnd ||
        newEnd - newStart < 0.1) {
      showMessage(
        'O intervalo indicado não é válido. Confirma o início e o fim.',
      );
      _updateTimeFields();
      return;
    }

    await player.pause();

    if (!mounted) return;

    setState(() {
      segmentStart = newStart;
      segmentEnd = newEnd;
      currentPosition = newStart;
    });

    await player.seek(
      Duration(milliseconds: (segmentStart * 1000).round()),
    );

    _updateTimeFields();
    _syncPreview();
    _syncPlayback();
  }

  // IMPORTAR MÚSICA

  Future<void> pickAudio() async {
    try {
      final result = await FilePicker.platform.pickFiles(
        type: FileType.audio,
        allowMultiple: false,
      );

      if (result == null || result.files.single.path == null) {
        return;
      }

      final path = result.files.single.path!;
      final file = File(path);

      String? title;
      String? artist;
      String? album;

      try {
        final metadata = readMetadata(
          file,
          getImage: false,
        );

        title = metadata.title?.trim();
        artist = metadata.artist?.trim();
        album = metadata.album?.trim();
      } catch (_) {}

      await player.stop();

      if (!mounted) return;

      setState(() {
        audioPath = path;
        audioName = result.files.single.name;

        titleController.text = title?.isNotEmpty == true
            ? title!
            : result.files.single.name.replaceAll(
                RegExp(r'\.[^.]+$'),
                '',
              );

        artistController.text = artist ?? '';
        albumName = album ?? '';

        segmentStart = 0;
        segmentEnd = 1;
        currentPosition = 0;

        lyricsController.clear();
        hasSyncedLyrics = false;

        lyricsStatus = 'A preparar pesquisa da letra...';
        isLoading = true;
      });

      await player.setFilePath(path);

      final duration =
          player.duration?.inMilliseconds.toDouble() ?? 1000;

      if (!mounted) return;

      setState(() {
        segmentStart = 0;
        segmentEnd = duration > 0 ? duration / 1000 : 1;
        currentPosition = 0;
        isLoading = false;
      });

      _updateTimeFields();

      await player.pause();
      await player.seek(Duration.zero);

      _syncPreview();

      if (titleController.text.trim().isNotEmpty &&
          artistController.text.trim().isNotEmpty) {
        await searchLyrics();
      } else {
        setState(() {
          lyricsStatus =
              'Confirma o título e o artista para pesquisar a letra.';
        });
      }
    } catch (e) {
      if (!mounted) return;

      setState(() {
        isLoading = false;
        lyricsStatus =
            'Não foi possível abrir o ficheiro de áudio.';
      });

      showMessage('Erro ao importar a música.');
    }
  }

  // IMPORTAR CAPA

  Future<void> pickImage() async {
    try {
      final XFile? image = await imagePicker.pickImage(
        source: ImageSource.gallery,
        imageQuality: 95,
      );

      if (image == null) return;

      final file = File(image.path);
      final bytes = await file.readAsBytes();

      final extension = image.path.toLowerCase();

      String mimeType = 'image/jpeg';

      if (extension.endsWith('.png')) {
        mimeType = 'image/png';
      } else if (extension.endsWith('.webp')) {
        mimeType = 'image/webp';
      }

      if (!mounted) return;

      setState(() {
        imagePath = image.path;
        imageData =
            'data:$mimeType;base64,${base64Encode(bytes)}';
      });

      _syncPreview();
    } catch (e) {
      showMessage('Não foi possível abrir a galeria.');
    }
  }

  // PESQUISAR LETRAS NO LRCLIB

  Future<void> searchLyrics() async {
    final title = titleController.text.trim();
    final artist = artistController.text.trim();

    if (title.isEmpty || artist.isEmpty) {
      showMessage('Indica o título e o artista.');
      return;
    }

    setState(() {
      isLoading = true;
      lyricsStatus = 'A procurar letras no LRCLIB...';
      hasSyncedLyrics = false;
    });

    try {
      final parameters = <String, String>{
        'track_name': title,
        'artist_name': artist,
      };

      if (albumName.isNotEmpty) {
        parameters['album_name'] = albumName;
      }

      if (player.duration != null) {
        parameters['duration'] =
            player.duration!.inSeconds.toString();
      }

      final url = Uri.https(
        'lrclib.net',
        '/api/get',
        parameters,
      );

      final response = await http.get(
        url,
        headers: {'User-Agent': 'KM Shorts/1.0'},
      ).timeout(const Duration(seconds: 20));

      Map<String, dynamic>? track;

      if (response.statusCode == 200) {
        track = jsonDecode(response.body)
            as Map<String, dynamic>;
      } else if (response.statusCode == 404) {
        final searchUrl = Uri.https(
          'lrclib.net',
          '/api/search',
          {'q': '$title $artist'},
        );

        final searchResponse = await http.get(
          searchUrl,
          headers: {'User-Agent': 'KM Shorts/1.0'},
        ).timeout(const Duration(seconds: 20));

        if (searchResponse.statusCode == 200) {
          final results =
              jsonDecode(searchResponse.body) as List;

          if (results.isNotEmpty) {
            track = results.first as Map<String, dynamic>;
          }
        }
      }

      if (!mounted) return;

      if (track == null) {
        setState(() {
          lyricsStatus =
              'Não encontrei a letra. Podes importá-la ou editá-la manualmente.';
        });
        return;
      }

      final synced =
          (track['syncedLyrics'] ?? '').toString().trim();
      final plain =
          (track['plainLyrics'] ?? '').toString().trim();

      if (synced.isNotEmpty) {
        lyricsController.text = synced;

        setState(() {
          hasSyncedLyrics = true;
          lyricsStatus = 'Letra sincronizada encontrada!';
        });
      } else if (plain.isNotEmpty) {
        lyricsController.text = plain;

        setState(() {
          hasSyncedLyrics = false;
          lyricsStatus =
              'Letra encontrada sem tempos. A sincronização terá de ser ajustada.';
        });
      } else {
        setState(() {
          lyricsStatus = 'A música não tem letra disponível.';
        });
      }

      _syncPreview();
    } catch (e) {
      if (mounted) {
        setState(() {
          lyricsStatus =
              'Erro ao contactar LRCLIB. Tenta novamente.';
        });
      }
    } finally {
      if (mounted) {
        setState(() {
          isLoading = false;
        });
      }
    }
  }

  // IMPORTAR FICHEIRO LRC OU TXT

  Future<void> importLyrics() async {
    try {
      final result = await FilePicker.platform.pickFiles(
        type: FileType.custom,
        allowedExtensions: ['lrc', 'txt'],
        allowMultiple: false,
      );

      if (result == null || result.files.single.path == null) {
        return;
      }

      final content = await File(
        result.files.single.path!,
      ).readAsString();

      if (!mounted) return;

      lyricsController.text = content;

      setState(() {
        hasSyncedLyrics = _containsTimestamps(content);

        lyricsStatus = hasSyncedLyrics
            ? 'Ficheiro LRC importado com tempos.'
            : 'Ficheiro TXT importado. Os tempos terão de ser ajustados.';
      });

      _syncPreview();
    } catch (e) {
      showMessage('Não foi possível importar as letras.');
    }
  }

  bool _containsTimestamps(String text) {
    return RegExp(
      r'\[\d{1,2}:\d{2}(?:\.\d{1,3})?\]',
    ).hasMatch(text);
  }

  // CONVERTER LETRAS PARA TEMPOS

  List<Map<String, dynamic>> _parseLyrics() {
    final raw = lyricsController.text.trim();

    if (raw.isEmpty) return [];

    final timestampPattern = RegExp(
      r'\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\]',
    );

    final result = <Map<String, dynamic>>[];

    for (final line in raw.split('\n')) {
      final matches =
          timestampPattern.allMatches(line).toList();

      if (matches.isNotEmpty) {
        final text = line.replaceAll(
          timestampPattern,
          '',
        ).trim();

        if (text.isEmpty) continue;

        for (final match in matches) {
          final minutes = int.parse(match.group(1)!);
          final seconds = int.parse(match.group(2)!);

          final fraction = (match.group(3) ?? '0')
              .padRight(3, '0')
              .substring(0, 3);

          final milliseconds = int.parse(fraction);

          final absoluteTime =
              minutes * 60 + seconds + milliseconds / 1000;

          final relativeTime = absoluteTime - segmentStart;

          if (relativeTime >= 0 &&
              relativeTime <= segmentEnd - segmentStart) {
            result.add({
              'time': relativeTime,
              'text': text,
            });
          }
        }
      }
    }

    result.sort(
      (a, b) => (a['time'] as double)
          .compareTo(b['time'] as double),
    );

    if (result.isEmpty && !_containsTimestamps(raw)) {
      final plainLines = raw
          .split('\n')
          .map((line) => line.trim())
          .where((line) => line.isNotEmpty)
          .toList();

      if (plainLines.isNotEmpty) {
        final duration = segmentEnd - segmentStart;
        final interval = duration / plainLines.length;

        for (int i = 0; i < plainLines.length; i++) {
          result.add({
            'time': i * interval,
            'text': plainLines[i],
          });
        }
      }
    }

    return result;
  }

  // DADOS DA PREVIEW E DA EXPORTAÇÃO

  Map<String, dynamic> _buildVideoData() {
    final duration = (segmentEnd - segmentStart)
        .clamp(0.1, 86400.0)
        .toDouble();

    return {
      'title': titleController.text.trim(),
      'artist': artistController.text.trim(),
      'cover': imageData ?? '',
      'segmentDuration': duration,
      'introDuration': 2.2,
      'lyrics': _parseLyrics(),
    };
  }

  Future<void> _syncPreview() async {
    if (!webReady) return;

    try {
      final data = _buildVideoData();

      await webController.runJavaScript(
        'window.kmSetData(${jsonEncode(data)});',
      );
    } catch (_) {}
  }

  Future<void> _syncPlayback() async {
    if (!webReady) return;

    final elapsed = (currentPosition - segmentStart)
        .clamp(
          0.0,
          (segmentEnd - segmentStart).clamp(0.1, 86400.0),
        );

    try {
      await webController.runJavaScript(
        'window.kmSetPlayback($elapsed, $isPlaying);',
      );
    } catch (_) {}
  }

  // POSIÇÃO DA MÚSICA E LIMITE DO EXCERTO

  void _onPositionChanged(Duration position) {
    final seconds = position.inMilliseconds / 1000;

    if (player.playing && seconds >= segmentEnd) {
      unawaited(_resetPlaybackToSegmentStart());
      return;
    }

    if (!mounted) return;

    setState(() {
      currentPosition = seconds;
    });

    _syncPlayback();
  }

  Future<void> _resetPlaybackToSegmentStart() async {
    await player.pause();

    await player.seek(
      Duration(
        milliseconds: (segmentStart * 1000).round(),
      ),
    );

    if (!mounted) return;

    setState(() {
      currentPosition = segmentStart;
      isPlaying = false;
    });

    _syncPlayback();
  }

  // REPRODUÇÃO

  Future<void> togglePlayback() async {
    if (audioPath == null) {
      showMessage('Importa primeiro uma música.');
      return;
    }

    try {
      if (player.playing) {
        await player.pause();
      } else {
        final current =
            player.position.inMilliseconds / 1000;

        if (current < segmentStart || current >= segmentEnd) {
          await player.seek(
            Duration(
              milliseconds: (segmentStart * 1000).round(),
            ),
          );

          if (mounted) {
            setState(() {
              currentPosition = segmentStart;
            });
          }
        }

        unawaited(player.play());
      }
    } catch (e) {
      showMessage('Erro ao reproduzir a música.');
    }
  }

  // DEFINIR EXCERTO

  void _changeSegment(RangeValues values) {
    setState(() {
      segmentStart = values.start;
      segmentEnd = values.end;

      startTimeController.text = formatSeconds(segmentStart);
      endTimeController.text = formatSeconds(segmentEnd);

      if (currentPosition < segmentStart ||
          currentPosition > segmentEnd) {
        currentPosition = segmentStart;
      }
    });

    _syncPreview();
  }

  Future<void> _finishSegmentAdjustment() async {
    await player.pause();

    await player.seek(
      Duration(
        milliseconds: (segmentStart * 1000).round(),
      ),
    );

    if (!mounted) return;

    setState(() {
      currentPosition = segmentStart;
      isPlaying = false;
    });

    _syncPreview();
    _syncPlayback();
  }

  // EXPORTAR MP4 E PARTILHAR

  Future<void> _exportVideo() async {
    if (isExporting) return;

    if (audioPath == null) {
      showMessage('Importa primeiro uma música.');
      return;
    }

    if (imageData == null) {
      showMessage('Importa a capa da música antes de exportar.');
      return;
    }

    if (titleController.text.trim().isEmpty ||
        artistController.text.trim().isEmpty) {
      showMessage('Preenche o título e o nome do artista.');
      return;
    }

    if (_parseLyrics().isEmpty) {
      showMessage(
        'Adiciona ou pesquisa as letras antes de exportar.',
      );
      return;
    }

    if (segmentEnd <= segmentStart) {
      showMessage('O excerto selecionado não é válido.');
      return;
    }

    setState(() {
      isExporting = true;
    });

    try {
      await player.pause();

      final videoData = _buildVideoData();

      final outputFile = await VideoExporter.export(
        videoData: videoData,
        audioPath: audioPath!,
        segmentStart: segmentStart,
        segmentEnd: segmentEnd,
        title: titleController.text.trim(),
        artist: artistController.text.trim(),
      );

      if (!mounted) return;

      await SharePlus.instance.share(
        ShareParams(
          title: 'KM Shorts',
          text: 'Vídeo criado com KM Shorts',
          files: [
            XFile(
              outputFile.path,
              mimeType: 'video/mp4',
            ),
          ],
        ),
      );

      if (mounted) {
        showMessage(
          'MP4 criado. Escolhe no menu onde o guardar ou partilhar.',
        );
      }
    } on ExportCancelledException {
      if (mounted) {
        showMessage('Exportação cancelada.');
      }
    } catch (e) {
      if (mounted) {
        showMessage(
          'Não foi possível exportar o vídeo: $e',
        );
      }
    } finally {
      if (mounted) {
        setState(() {
          isExporting = false;
        });
      }
    }
  }

  // CONTROLOS DA PREVIEW

  Future<void> toggleGhost() async {
    if (!webReady) return;

    try {
      await webController.runJavaScript(
        'window.kmToggleGhost();',
      );
    } catch (_) {}
  }

  void showMessage(String message) {
    if (!mounted) return;

    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(message),
        behavior: SnackBarBehavior.floating,
        backgroundColor: const Color(0xFF292532),
      ),
    );
  }

  // LIMPAR PROJETO

  Future<void> clearProject() async {
    if (isExporting) {
      showMessage('Aguarda que a exportação termine.');
      return;
    }

    await player.stop();

    if (!mounted) return;

    setState(() {
      audioPath = null;
      imagePath = null;
      imageData = null;

      audioName = 'Escolhe uma música';
      albumName = '';

      segmentStart = 0;
      segmentEnd = 1;
      currentPosition = 0;

      isPlaying = false;
      hasSyncedLyrics = false;

      titleController.clear();
      artistController.clear();
      lyricsController.clear();

      startTimeController.text = '00:00.000';
      endTimeController.text = '00:00.000';

      lyricsStatus =
          'Ainda não foi pesquisada nenhuma letra.';
    });

    await _syncPreview();
    await _syncPlayback();
  }

  @override
  void dispose() {
    positionSubscription?.cancel();
    playerStateSubscription?.cancel();

    player.dispose();

    titleController.removeListener(_syncPreview);
    artistController.removeListener(_syncPreview);
    lyricsController.removeListener(_syncPreview);

    titleController.dispose();
    artistController.dispose();
    lyricsController.dispose();

    startTimeController.dispose();
    endTimeController.dispose();

    super.dispose();
  }

  // ELEMENTOS VISUAIS

  Widget _sectionTitle(
    String number,
    String title,
    String subtitle,
  ) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 15),
      child: Row(
        children: [
          Container(
            width: 34,
            height: 34,
            decoration: BoxDecoration(
              color: accent.withOpacity(0.14),
              borderRadius: BorderRadius.circular(11),
            ),
            alignment: Alignment.center,
            child: Text(
              number,
              style: const TextStyle(
                color: accent,
                fontWeight: FontWeight.w900,
              ),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  title,
                  style: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 0.3,
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  subtitle,
                  style: const TextStyle(
                    color: muted,
                    fontSize: 11,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _panel({required Widget child}) {
    return Container(
      padding: const EdgeInsets.all(17),
      decoration: BoxDecoration(
        color: panel,
        borderRadius: BorderRadius.circular(20),
        border: Border.all(
          color: Colors.white.withOpacity(0.07),
        ),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withOpacity(0.18),
            blurRadius: 18,
            offset: const Offset(0, 8),
          ),
        ],
      ),
      child: child,
    );
  }

  Widget _actionButton({
    required String label,
    required IconData icon,
    required VoidCallback? onPressed,
    bool primary = false,
    bool compact = false,
  }) {
    return SizedBox(
      height: compact ? 44 : 50,
      child: primary
          ? FilledButton.icon(
              onPressed: onPressed,
              icon: Icon(icon, size: 19),
              label: Text(
                label,
                style: const TextStyle(
                  fontWeight: FontWeight.w800,
                  fontSize: 12,
                ),
              ),
              style: FilledButton.styleFrom(
                backgroundColor: accent,
                foregroundColor: const Color(0xFF160D20),
                disabledBackgroundColor: Colors.white12,
                disabledForegroundColor: Colors.white38,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(13),
                ),
              ),
            )
          : OutlinedButton.icon(
              onPressed: onPressed,
              icon: Icon(icon, size: 18),
              label: Text(
                label,
                style: const TextStyle(
                  fontWeight: FontWeight.w700,
                  fontSize: 12,
                ),
              ),
              style: OutlinedButton.styleFrom(
                foregroundColor: Colors.white,
                side: BorderSide(
                  color: accent.withOpacity(0.35),
                ),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(13),
                ),
              ),
            ),
    );
  }

  Widget _buildPreview() {
    return Column(
      children: [
        AspectRatio(
          aspectRatio: 9 / 16,
          child: Container(
            clipBehavior: Clip.antiAlias,
            decoration: BoxDecoration(
              color: background,
              borderRadius: BorderRadius.circular(22),
              border: Border.all(
                color: accent.withOpacity(0.45),
                width: 1.2,
              ),
              boxShadow: [
                BoxShadow(
                  color: accent.withOpacity(0.12),
                  blurRadius: 28,
                  spreadRadius: 1,
                ),
              ],
            ),
            child: webReady
                ? WebViewWidget(controller: webController)
                : const Center(
                    child: CircularProgressIndicator(
                      color: accent,
                    ),
                  ),
          ),
        ),
        const SizedBox(height: 12),
        Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            const Icon(
              Icons.smartphone,
              color: muted,
              size: 15,
            ),
            const SizedBox(width: 6),
            const Text(
              'PRÉ-VISUALIZAÇÃO 9:16',
              style: TextStyle(
                color: muted,
                fontSize: 10,
                fontWeight: FontWeight.w800,
                letterSpacing: 1.2,
              ),
            ),
            const SizedBox(width: 12),
            TextButton.icon(
              onPressed: toggleGhost,
              icon: const Icon(Icons.crop_free, size: 15),
              label: const Text(
                'Zonas seguras',
                style: TextStyle(fontSize: 11),
              ),
              style: TextButton.styleFrom(
                foregroundColor: accent,
              ),
            ),
          ],
        ),
      ],
    );
  }

  // PAINEL 01 - IMPORTAÇÃO

  Widget _buildImportPanel() {
    return _panel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _sectionTitle(
            '01',
            'Importar conteúdos',
            'Escolhe a música e a imagem de fundo.',
          ),
          Row(
            children: [
              Expanded(
                child: _actionButton(
                  label: 'MÚSICA',
                  icon: Icons.audio_file_rounded,
                  onPressed:
                      isLoading || isExporting ? null : pickAudio,
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: _actionButton(
                  label: 'CAPA',
                  icon: Icons.image_rounded,
                  onPressed: isExporting ? null : pickImage,
                ),
              ),
            ],
          ),
          const SizedBox(height: 14),
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: Colors.white.withOpacity(0.035),
              borderRadius: BorderRadius.circular(12),
            ),
            child: Row(
              children: [
                Icon(
                  audioPath == null
                      ? Icons.music_note_rounded
                      : Icons.check_circle_rounded,
                  color: audioPath == null
                      ? muted
                      : Colors.greenAccent,
                  size: 19,
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Text(
                    audioName,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      color: Colors.white70,
                      fontSize: 12,
                    ),
                  ),
                ),
              ],
            ),
          ),
          if (imagePath != null) ...[
            const SizedBox(height: 8),
            const Row(
              children: [
                Icon(
                  Icons.check_circle_rounded,
                  color: Colors.greenAccent,
                  size: 16,
                ),
                SizedBox(width: 7),
                Text(
                  'Capa carregada com sucesso',
                  style: TextStyle(
                    color: Colors.greenAccent,
                    fontSize: 11,
                  ),
                ),
              ],
            ),
          ],
        ],
      ),
    );
  }

  // PAINEL 02 - DETALHES

  Widget _buildDetailsPanel() {
    return _panel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _sectionTitle(
            '02',
            'Detalhes da música',
            'Confirma os dados que vão aparecer no vídeo.',
          ),
          TextField(
            controller: titleController,
            textCapitalization: TextCapitalization.sentences,
            decoration: const InputDecoration(
              labelText: 'Título da música',
              prefixIcon: Icon(Icons.music_note_rounded),
            ),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: artistController,
            textCapitalization: TextCapitalization.words,
            decoration: const InputDecoration(
              labelText: 'Artista',
              prefixIcon: Icon(Icons.person_outline_rounded),
            ),
          ),
        ],
      ),
    );
  }

  // PAINEL 03 - LETRAS

  Widget _buildLyricsPanel() {
    return _panel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _sectionTitle(
            '03',
            'Letras da música',
            'Pesquisa, importa ou edita as letras.',
          ),
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: hasSyncedLyrics
                  ? Colors.green.withOpacity(0.12)
                  : Colors.white.withOpacity(0.035),
              borderRadius: BorderRadius.circular(12),
              border: Border.all(
                color: hasSyncedLyrics
                    ? Colors.greenAccent.withOpacity(0.35)
                    : Colors.white10,
              ),
            ),
            child: Row(
              children: [
                Icon(
                  isLoading
                      ? Icons.sync
                      : hasSyncedLyrics
                          ? Icons.check_circle
                          : Icons.info_outline,
                  color: isLoading
                      ? accent
                      : hasSyncedLyrics
                          ? Colors.greenAccent
                          : Colors.orangeAccent,
                  size: 20,
                ),
                const SizedBox(width: 9),
                Expanded(
                  child: Text(
                    lyricsStatus,
                    style: TextStyle(
                      color: hasSyncedLyrics
                          ? Colors.greenAccent
                          : Colors.white70,
                      fontSize: 12,
                      fontWeight: hasSyncedLyrics
                          ? FontWeight.w800
                          : FontWeight.normal,
                    ),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
          _actionButton(
            label: isLoading
                ? 'A PROCURAR...'
                : 'PROCURAR NO LRCLIB',
            icon: Icons.search_rounded,
            onPressed:
                isLoading || isExporting ? null : searchLyrics,
            primary: true,
          ),
          const SizedBox(height: 9),
          _actionButton(
            label: 'IMPORTAR FICHEIRO LRC / TXT',
            icon: Icons.file_open_rounded,
            onPressed: isExporting ? null : importLyrics,
          ),
          const SizedBox(height: 12),
          TextField(
            controller: lyricsController,
            minLines: 5,
            maxLines: 10,
            decoration: const InputDecoration(
              hintText: 'As letras da música aparecem aqui...',
              alignLabelWithHint: true,
            ),
          ),
          const SizedBox(height: 10),
          Row(
            children: [
              Icon(
                hasSyncedLyrics
                    ? Icons.verified_rounded
                    : Icons.schedule_rounded,
                color: hasSyncedLyrics
                    ? Colors.greenAccent
                    : Colors.orangeAccent,
                size: 15,
              ),
              const SizedBox(width: 7),
              Expanded(
                child: Text(
                  hasSyncedLyrics
                      ? 'Letras com marcações de tempo'
                      : 'Sem marcações de tempo confirmadas',
                  style: TextStyle(
                    color: hasSyncedLyrics
                        ? Colors.greenAccent
                        : Colors.orangeAccent,
                    fontSize: 11,
                  ),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }

  // PAINEL 04 - EXCERTO

  Widget _buildSegmentPanel(double maxDuration) {
    final safeMax = maxDuration > 0.1
        ? maxDuration
        : 1.0;

    final safeStart = segmentStart
        .clamp(0.0, safeMax - 0.01)
        .toDouble();

    final safeEnd = segmentEnd
        .clamp(safeStart + 0.01, safeMax)
        .toDouble();

    return _panel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _sectionTitle(
            '04',
            'Escolher excerto',
            'Define exatamente onde o vídeo começa e termina.',
          ),
          Row(
            children: [
              Expanded(
                child: _timeInput(
                  label: 'INÍCIO',
                  controller: startTimeController,
                  onSubmitted: (_) => _applySegmentFields(),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: _timeInput(
                  label: 'FIM',
                  controller: endTimeController,
                  onSubmitted: (_) => _applySegmentFields(),
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          SizedBox(
            height: 43,
            child: FilledButton.icon(
              onPressed:
                  audioPath == null || isExporting
                      ? null
                      : _applySegmentFields,
              icon: const Icon(
                Icons.check_rounded,
                size: 18,
              ),
              label: const Text(
                'APLICAR TEMPOS',
                style: TextStyle(
                  fontWeight: FontWeight.w800,
                  fontSize: 11,
                ),
              ),
              style: FilledButton.styleFrom(
                backgroundColor: accent.withOpacity(0.2),
                foregroundColor: accent,
                disabledBackgroundColor: Colors.white10,
                disabledForegroundColor: Colors.white30,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                ),
              ),
            ),
          ),
          const SizedBox(height: 15),
          if (audioPath != null && safeMax > 0.1)
            RangeSlider(
              values: RangeValues(safeStart, safeEnd),
              min: 0,
              max: safeMax,
              activeColor: accent,
              inactiveColor: Colors.white12,
              labels: RangeLabels(
                formatSeconds(safeStart),
                formatSeconds(safeEnd),
              ),
              onChanged: isExporting
                  ? null
                  : (values) {
                      if (values.end - values.start < 0.1) {
                        return;
                      }
                      _changeSegment(values);
                    },
              onChangeEnd: (_) {
                _finishSegmentAdjustment();
              },
            ),
          const SizedBox(height: 5),
          Text(
            'Duração selecionada: ${formatSeconds(segmentEnd - segmentStart)}',
            textAlign: TextAlign.center,
            style: const TextStyle(
              color: muted,
              fontSize: 11,
            ),
          ),
          const SizedBox(height: 5),
          const Text(
            'Podes arrastar os dois marcadores ou escrever os tempos exatos.',
            textAlign: TextAlign.center,
            style: TextStyle(
              color: muted,
              fontSize: 10,
            ),
          ),
        ],
      ),
    );
  }

  Widget _timeInput({
    required String label,
    required TextEditingController controller,
    required ValueChanged<String> onSubmitted,
  }) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: const TextStyle(
            color: muted,
            fontSize: 9,
            fontWeight: FontWeight.w900,
            letterSpacing: 1,
          ),
        ),
        const SizedBox(height: 7),
        TextField(
          controller: controller,
          enabled: audioPath != null && !isExporting,
          keyboardType: TextInputType.datetime,
          textAlign: TextAlign.center,
          style: const TextStyle(
            fontSize: 17,
            fontWeight: FontWeight.w800,
            fontFeatures: [FontFeature.tabularFigures()],
          ),
          decoration: const InputDecoration(
            hintText: '00:00.000',
            prefixIcon: Icon(
              Icons.schedule_rounded,
              size: 17,
            ),
            contentPadding: EdgeInsets.symmetric(
              horizontal: 8,
              vertical: 13,
            ),
          ),
          onSubmitted: onSubmitted,
          onEditingComplete: () =>
              onSubmitted(controller.text),
        ),
      ],
    );
  }

  // PAINEL 05 - REPRODUÇÃO

  Widget _buildPlaybackPanel() {
    final progress = segmentEnd > segmentStart
        ? ((currentPosition - segmentStart) /
                (segmentEnd - segmentStart))
            .clamp(0.0, 1.0)
        : 0.0;

    return _panel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _sectionTitle(
            '05',
            'Ouvir e verificar',
            'Confirma a sincronização antes de exportar.',
          ),
          Row(
            children: [
              IconButton.filled(
                onPressed:
                    isLoading || isExporting
                        ? null
                        : togglePlayback,
                style: IconButton.styleFrom(
                  backgroundColor: accent,
                  foregroundColor: const Color(0xFF160D20),
                  fixedSize: const Size(54, 54),
                ),
                icon: Icon(
                  isPlaying
                      ? Icons.pause_rounded
                      : Icons.play_arrow_rounded,
                  size: 29,
                ),
              ),
              const SizedBox(width: 13),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      isPlaying ? 'A reproduzir' : 'Em pausa',
                      style: const TextStyle(
                        fontWeight: FontWeight.w800,
                        fontSize: 13,
                      ),
                    ),
                    const SizedBox(height: 3),
                    const Text(
                      'Pré-visualiza o resultado',
                      style: TextStyle(
                        color: muted,
                        fontSize: 11,
                      ),
                    ),
                  ],
                ),
              ),
              Text(
                formatSeconds(currentPosition),
                style: const TextStyle(
                  color: accent,
                  fontWeight: FontWeight.w800,
                  fontSize: 12,
                ),
              ),
            ],
          ),
          const SizedBox(height: 15),
          ClipRRect(
            borderRadius: BorderRadius.circular(10),
            child: LinearProgressIndicator(
              value: progress,
              minHeight: 5,
              backgroundColor: Colors.white12,
              color: accent,
            ),
          ),
          const SizedBox(height: 8),
          Align(
            alignment: Alignment.centerRight,
            child: Text(
              'Fim: ${formatSeconds(segmentEnd)}',
              style: const TextStyle(
                color: muted,
                fontSize: 10,
              ),
            ),
          ),
        ],
      ),
    );
  }

  // PAINEL 06 - EXPORTAÇÃO

  Widget _buildExportPanel(bool canExport) {
    return _panel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _sectionTitle(
            '06',
            'Criar vídeo',
            'Exporta o teu Short musical em formato vertical.',
          ),
          Container(
            padding: const EdgeInsets.all(13),
            decoration: BoxDecoration(
              color: accent.withOpacity(0.07),
              borderRadius: BorderRadius.circular(13),
              border: Border.all(
                color: accent.withOpacity(0.16),
              ),
            ),
            child: const Row(
              children: [
                Icon(
                  Icons.movie_creation_outlined,
                  color: accent,
                  size: 22,
                ),
                SizedBox(width: 11),
                Expanded(
                  child: Text(
                    'Vídeo vertical 9:16, pronto para partilhar no YouTube Shorts.',
                    style: TextStyle(
                      color: Colors.white70,
                      fontSize: 11,
                      height: 1.4,
                    ),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 14),
          SizedBox(
            height: 54,
            child: FilledButton.icon(
              onPressed:
                  canExport && !isExporting
                      ? _exportVideo
                      : null,
              icon: isExporting
                  ? const SizedBox(
                      width: 19,
                      height: 19,
                      child: CircularProgressIndicator(
                        strokeWidth: 2,
                        color: Color(0xFF160D20),
                      ),
                    )
                  : const Icon(
                      Icons.rocket_launch_rounded,
                    ),
              label: Text(
                isExporting
                    ? 'A CRIAR O VÍDEO...'
                    : 'CRIAR E PARTILHAR MP4',
                style: const TextStyle(
                  fontWeight: FontWeight.w900,
                  letterSpacing: 0.5,
                ),
              ),
              style: FilledButton.styleFrom(
                backgroundColor: accent,
                foregroundColor: const Color(0xFF160D20),
                disabledBackgroundColor: Colors.white12,
                disabledForegroundColor: Colors.white38,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(15),
                ),
              ),
            ),
          ),
          if (!canExport && !isExporting) ...[
            const SizedBox(height: 10),
            const Text(
              'Para exportar, importa uma música, uma capa e adiciona as letras.',
              textAlign: TextAlign.center,
              style: TextStyle(
                color: muted,
                fontSize: 10,
              ),
            ),
          ],
        ],
      ),
    );
  }

  // INTERFACE PRINCIPAL

  @override
  Widget build(BuildContext context) {
    final duration =
        player.duration?.inMilliseconds.toDouble() ?? 1000;

    final maxDuration = duration > 100
        ? duration / 1000
        : 1.0;

    final canExport = audioPath != null &&
        imageData != null &&
        titleController.text.trim().isNotEmpty &&
        artistController.text.trim().isNotEmpty &&
        _parseLyrics().isNotEmpty &&
        segmentEnd > segmentStart;

    final controls = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _buildImportPanel(),
        const SizedBox(height: 13),
        _buildDetailsPanel(),
        const SizedBox(height: 13),
        _buildLyricsPanel(),
        const SizedBox(height: 13),
        _buildSegmentPanel(maxDuration),
        const SizedBox(height: 13),
        _buildPlaybackPanel(),
        const SizedBox(height: 13),
        _buildExportPanel(canExport),
        const SizedBox(height: 25),
      ],
    );

    return Scaffold(
      backgroundColor: background,
      appBar: AppBar(
        backgroundColor: background,
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        titleSpacing: 18,
        title: Row(
          children: [
            Container(
              width: 36,
              height: 36,
              decoration: BoxDecoration(
                gradient: const LinearGradient(
                  colors: [
                    Color(0xFF8C45D8),
                    Color(0xFFD49AFF),
                  ],
                ),
                borderRadius: BorderRadius.circular(11),
              ),
              alignment: Alignment.center,
              child: const Text(
                'KM',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 14,
                  fontWeight: FontWeight.w900,
                  letterSpacing: -1,
                ),
              ),
            ),
            const SizedBox(width: 10),
            const Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'KM SHORTS',
                  style: TextStyle(
                    fontWeight: FontWeight.w900,
                    letterSpacing: 1.5,
                    fontSize: 15,
                  ),
                ),
                Text(
                  'MUSIC VIDEO CREATOR',
                  style: TextStyle(
                    color: muted,
                    fontSize: 8,
                    letterSpacing: 1.5,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ],
            ),
          ],
        ),
        actions: [
          IconButton(
            onPressed: isExporting ? null : clearProject,
            icon: const Icon(Icons.refresh_rounded),
            tooltip: 'Limpar projeto',
          ),
          const SizedBox(width: 7),
        ],
      ),
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, constraints) {
            final wideLayout = constraints.maxWidth >= 850;

            if (wideLayout) {
              return Row(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Expanded(
                    flex: 5,
                    child: Center(
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(
                          maxWidth: 420,
                          maxHeight: 820,
                        ),
                        child: Padding(
                          padding: const EdgeInsets.all(18),
                          child: _buildPreview(),
                        ),
                      ),
                    ),
                  ),
                  const VerticalDivider(
                    width: 1,
                    color: Colors.white12,
                  ),
                  Expanded(
                    flex: 6,
                    child: ListView(
                      padding: const EdgeInsets.all(18),
                      children: [
                        _buildHeading(),
                        const SizedBox(height: 17),
                        controls,
                      ],
                    ),
                  ),
                ],
              );
            }

            return ListView(
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 20),
              children: [
                _buildHeading(),
                const SizedBox(height: 18),
                Center(
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(
                      maxWidth: 370,
                    ),
                    child: _buildPreview(),
                  ),
                ),
                const SizedBox(height: 17),
                controls,
              ],
            );
          },
        ),
      ),
    );
  }

  Widget _buildHeading() {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Text(
          'CREATE YOUR MUSIC SHORT',
          style: TextStyle(
            color: accent,
            fontWeight: FontWeight.w900,
            letterSpacing: 1.8,
            fontSize: 11,
          ),
        ),
        const SizedBox(height: 6),
        const Text(
          'Transforma as tuas músicas em vídeos.',
          style: TextStyle(
            fontWeight: FontWeight.w800,
            fontSize: 20,
            height: 1.2,
          ),
        ),
        const SizedBox(height: 5),
        const Text(
          'Prepara a capa, sincroniza as letras e cria o teu próximo Short.',
          style: TextStyle(
            color: muted,
            fontSize: 11,
            height: 1.5,
          ),
        ),
      ],
    );
  }
}
