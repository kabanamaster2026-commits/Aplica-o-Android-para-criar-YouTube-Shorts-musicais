
import 'dart:async';
import 'dart:convert';
import 'dart:io';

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

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'KM Shorts',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        brightness: Brightness.dark,
        scaffoldBackgroundColor: const Color(0xFF09090D),
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFFB36BFF),
          brightness: Brightness.dark,
        ),
        useMaterial3: true,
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

  static const Color accent = Color(0xFFCE91FF);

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

      await webController.setBackgroundColor(
        const Color(0xFF0B0A10),
      );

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
        showMessage('Não foi possível carregar a preview: $e');
      }
    }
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

      final duration = player.duration?.inSeconds.toDouble() ?? 1;

      if (!mounted) return;

      setState(() {
        segmentStart = 0;
        segmentEnd = duration > 0 ? duration : 1;
        currentPosition = 0;
        isLoading = false;
      });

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
        lyricsStatus = 'Não foi possível abrir o ficheiro de áudio.';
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

      setState(() {
        imagePath = image.path;
        imageData = 'data:$mimeType;base64,${base64Encode(bytes)}';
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
        track = jsonDecode(response.body) as Map<String, dynamic>;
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
          final results = jsonDecode(searchResponse.body) as List;

          if (results.isNotEmpty) {
            track = results.first as Map<String, dynamic>;
          }
        }
      }

      if (track == null) {
        setState(() {
          lyricsStatus =
              'Não encontrei a letra. Podes importá-la ou editá-la manualmente.';
        });
        return;
      }

      final synced = (track['syncedLyrics'] ?? '').toString().trim();
      final plain = (track['plainLyrics'] ?? '').toString().trim();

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
      final matches = timestampPattern.allMatches(line).toList();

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

    // Letras sem timestamps: tempos aproximados.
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

  // SINCRONIZAR POSIÇÃO DA MÚSICA COM A PREVIEW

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

  void _onPositionChanged(Duration position) {
    final seconds = position.inMilliseconds / 1000;

    if (player.playing && seconds >= segmentEnd) {
      player.pause();
      player.seek(
        Duration(milliseconds: (segmentStart * 1000).round()),
      );
      return;
    }

    if (!mounted) return;

    setState(() {
      currentPosition = seconds;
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
        final current = player.position.inMilliseconds / 1000;

        if (current < segmentStart || current >= segmentEnd) {
          await player.seek(
            Duration(
              milliseconds: (segmentStart * 1000).round(),
            ),
          );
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
    });

    _syncPreview();
  }

  Future<void> _finishSegmentAdjustment() async {
    await player.pause();

    await player.seek(
      Duration(milliseconds: (segmentStart * 1000).round()),
    );

    if (mounted) {
      setState(() {
        currentPosition = segmentStart;
      });
    }

    _syncPlayback();
  }

  // EXPORTAR MP4 E ABRIR MENU DE PARTILHA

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
      showMessage('Adiciona ou pesquisa as letras antes de exportar.');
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
    } catch (e) {
      if (mounted) {
        showMessage('Não foi possível exportar o vídeo: $e');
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
      SnackBar(content: Text(message)),
    );
  }

  String formatSeconds(double seconds) {
    final value = seconds.floor();
    final minutes = value ~/ 60;
    final remaining = value % 60;

    return '${minutes.toString().padLeft(2, '0')}:'
        '${remaining.toString().padLeft(2, '0')}';
  }

  Future<void> clearProject() async {
    if (isExporting) {
      showMessage('Aguarda que a exportação termine.');
      return;
    }

    await player.stop();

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

      lyricsStatus = 'Ainda não foi pesquisada nenhuma letra.';
    });

    await _syncPreview();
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

    super.dispose();
  }

  // INTERFACE

  @override
  Widget build(BuildContext context) {
    final duration = player.duration?.inSeconds.toDouble() ?? 1;
    final maxDuration = duration > 0 ? duration : 1.0;

    final safeStart = segmentStart
        .clamp(0.0, maxDuration)
        .toDouble();

    final safeEnd = segmentEnd
        .clamp(
          (safeStart + 0.01).clamp(0.0, maxDuration),
          maxDuration,
        )
        .toDouble();

    final canExport = audioPath != null &&
        imageData != null &&
        titleController.text.trim().isNotEmpty &&
        artistController.text.trim().isNotEmpty &&
        _parseLyrics().isNotEmpty &&
        segmentEnd > segmentStart;

    Widget preview = Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        AspectRatio(
          aspectRatio: 9 / 16,
          child: Container(
            clipBehavior: Clip.antiAlias,
            decoration: BoxDecoration(
              color: const Color(0xFF0B0A10),
              borderRadius: BorderRadius.circular(18),
              border: Border.all(
                color: const Color(0xFF55406B),
              ),
              boxShadow: [
                BoxShadow(
                  color: accent.withOpacity(0.12),
                  blurRadius: 24,
                  spreadRadius: 2,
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
        const SizedBox(height: 10),
        OutlinedButton.icon(
          onPressed: toggleGhost,
          icon: const Icon(Icons.crop_free),
          label: const Text('Zonas do YouTube'),
        ),
      ],
    );

    Widget sectionTitle(String value) {
      return Padding(
        padding: const EdgeInsets.only(bottom: 12, top: 20),
        child: Text(
          value,
          style: const TextStyle(
            color: accent,
            fontWeight: FontWeight.w800,
            letterSpacing: 1.1,
            fontSize: 13,
          ),
        ),
      );
    }

    Widget controls = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        sectionTitle('1. IMPORTAR CONTEÚDOS'),
        Row(
          children: [
            Expanded(
              child: OutlinedButton.icon(
                onPressed: isLoading || isExporting
                    ? null
                    : pickAudio,
                icon: const Icon(Icons.audio_file),
                label: const Text('MÚSICA'),
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: OutlinedButton.icon(
                onPressed: isExporting ? null : pickImage,
                icon: const Icon(Icons.image_outlined),
                label: const Text('CAPA'),
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
        Text(
          audioName,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: Colors.white70),
        ),
        if (imagePath != null)
          const Text(
            'Capa carregada.',
            style: TextStyle(color: Colors.greenAccent),
          ),

        sectionTitle('2. DETALHES DA MÚSICA'),
        TextField(
          controller: titleController,
          decoration: const InputDecoration(
            labelText: 'Título da música',
            filled: true,
          ),
        ),
        const SizedBox(height: 10),
        TextField(
          controller: artistController,
          decoration: const InputDecoration(
            labelText: 'Artista',
            filled: true,
          ),
        ),

        sectionTitle('3. LETRAS DA MÚSICA'),
        Text(
          lyricsStatus,
          style: const TextStyle(color: Colors.white70),
        ),
        const SizedBox(height: 8),
        OutlinedButton.icon(
          onPressed: isLoading || isExporting
              ? null
              : searchLyrics,
          icon: const Icon(Icons.search),
          label: const Text('PROCURAR LETRA NO LRCLIB'),
        ),
        OutlinedButton.icon(
          onPressed: isExporting ? null : importLyrics,
          icon: const Icon(Icons.file_open),
          label: const Text('IMPORTAR LRC / TXT'),
        ),
        TextField(
          controller: lyricsController,
          minLines: 5,
          maxLines: 10,
          decoration: const InputDecoration(
            hintText: 'Coloca aqui as letras da música.',
            filled: true,
            alignLabelWithHint: true,
          ),
        ),
        const SizedBox(height: 8),
        Text(
          hasSyncedLyrics
              ? 'As letras contêm marcações de tempo.'
              : 'As letras não têm marcações de tempo confirmadas.',
          style: TextStyle(
            color: hasSyncedLyrics
                ? Colors.greenAccent
                : Colors.orangeAccent,
            fontSize: 12,
          ),
        ),

        sectionTitle('4. ESCOLHER EXCERTO'),
        Text(
          'Início: ${formatSeconds(segmentStart)}     '
          'Fim: ${formatSeconds(segmentEnd)}',
          style: const TextStyle(fontWeight: FontWeight.bold),
        ),
        if (audioPath != null && maxDuration > 1)
          RangeSlider(
            values: RangeValues(safeStart, safeEnd),
            min: 0,
            max: maxDuration,
            onChanged: isExporting
                ? null
                : (values) {
                    if (values.end - values.start < 1) return;
                    _changeSegment(values);
                  },
            onChangeEnd: (_) {
              _finishSegmentAdjustment();
            },
          ),
        Text(
          'Duração do excerto: '
          '${formatSeconds(segmentEnd - segmentStart)}',
          style: const TextStyle(color: Colors.white60),
        ),

        sectionTitle('5. OUVIR E VERIFICAR'),
        Card(
          color: const Color(0xFF17151F),
          child: Padding(
            padding: const EdgeInsets.all(12),
            child: Column(
              children: [
                Row(
                  children: [
                    IconButton.filled(
                      onPressed: isLoading || isExporting
                          ? null
                          : togglePlayback,
                      icon: Icon(
                        isPlaying
                            ? Icons.pause
                            : Icons.play_arrow,
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        isPlaying
                            ? 'A reproduzir excerto'
                            : 'Reprodução em pausa',
                      ),
                    ),
                  ],
                ),
                Row(
                  mainAxisAlignment:
                      MainAxisAlignment.spaceBetween,
                  children: [
                    Text(formatSeconds(currentPosition)),
                    Text(formatSeconds(segmentEnd)),
                  ],
                ),
                LinearProgressIndicator(
                  value: segmentEnd > segmentStart
                      ? ((currentPosition - segmentStart) /
                              (segmentEnd - segmentStart))
                          .clamp(0.0, 1.0)
                      : 0,
                  backgroundColor: Colors.white12,
                  color: accent,
                ),
              ],
            ),
          ),
        ),

        sectionTitle('6. EXPORTAÇÃO DO VÍDEO'),
        const Text(
          'Cria o vídeo vertical com a capa, as letras e o excerto '
          'selecionado. No final, podes guardar ou partilhar o MP4.',
          style: TextStyle(color: Colors.white60),
        ),
        const SizedBox(height: 12),
        SizedBox(
          height: 52,
          child: FilledButton.icon(
            onPressed: canExport && !isExporting
                ? _exportVideo
                : null,
            icon: isExporting
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(
                      strokeWidth: 2,
                    ),
                  )
                : const Icon(Icons.movie_creation_outlined),
            label: Text(
              isExporting
                  ? 'A CRIAR O VÍDEO...'
                  : 'CRIAR E PARTILHAR MP4',
            ),
          ),
        ),
        if (!canExport && !isExporting)
          const Padding(
            padding: EdgeInsets.only(top: 8),
            child: Text(
              'Para exportar, importa uma música, uma capa e adiciona as letras.',
              style: TextStyle(
                color: Colors.white54,
                fontSize: 12,
              ),
            ),
          ),
        const SizedBox(height: 24),
      ],
    );

    return Scaffold(
      appBar: AppBar(
        title: const Text(
          'KM SHORTS',
          style: TextStyle(
            fontWeight: FontWeight.w900,
            letterSpacing: 2,
            color: accent,
          ),
        ),
        actions: [
          IconButton(
            onPressed: isExporting ? null : clearProject,
            icon: const Icon(Icons.refresh),
            tooltip: 'Limpar projeto',
          ),
        ],
      ),
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, constraints) {
            final landscape =
                constraints.maxWidth > constraints.maxHeight;

            if (landscape) {
              return Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(
                    flex: 5,
                    child: Center(
                      child: FittedBox(
                        fit: BoxFit.contain,
                        child: SizedBox(
                          width: 350,
                          child: preview,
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
                      padding: const EdgeInsets.fromLTRB(
                        18,
                        8,
                        18,
                        24,
                      ),
                      children: [
                        const Text(
                          'CREATE YOUR MUSIC SHORT',
                          style: TextStyle(
                            fontWeight: FontWeight.bold,
                            letterSpacing: 1.5,
                            color: accent,
                            fontSize: 12,
                          ),
                        ),
                        const SizedBox(height: 4),
                        const Text(
                          'Prepara a música, sincroniza as letras e '
                          'ajusta o vídeo antes de exportar.',
                          style: TextStyle(
                            color: Colors.white60,
                            fontSize: 12,
                          ),
                        ),
                        controls,
                      ],
                    ),
                  ),
                ],
              );
            }

            return ListView(
              padding: const EdgeInsets.all(16),
              children: [
                const Text(
                  'CREATE YOUR MUSIC SHORT',
                  style: TextStyle(
                    fontWeight: FontWeight.bold,
                    letterSpacing: 1.5,
                    color: accent,
                    fontSize: 12,
                  ),
                ),
                const SizedBox(height: 4),
                const Text(
                  'Prepara a música, sincroniza as letras e '
                  'ajusta o vídeo antes de exportar.',
                  style: TextStyle(
                    color: Colors.white60,
                    fontSize: 12,
                  ),
                ),
                const SizedBox(height: 16),
                Center(
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(
                      maxWidth: 350,
                    ),
                    child: preview,
                  ),
                ),
                controls,
              ],
            );
          },
        ),
      ),
    );
  }
}
