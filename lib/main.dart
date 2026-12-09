import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:file_picker/file_picker.dart';
import 'package:just_audio/just_audio.dart';
import 'package:audio_metadata_reader/audio_metadata_reader.dart';
import 'package:http/http.dart' as http;

void main() {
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

  final titleController = TextEditingController();
  final artistController = TextEditingController();
  final lyricsController = TextEditingController();

  String? audioPath;
  String? imagePath;

  String audioName = 'Escolhe uma música';
  String albumName = '';
  String lyricsStatus = 'Ainda não foi pesquisada nenhuma letra.';

  bool isPlaying = false;
  bool isLoading = false;

  Future<void> pickAudio() async {
    final result = await FilePicker.platform.pickFiles(
      type: FileType.audio,
      allowMultiple: false,
    );

    if (result == null || result.files.single.path == null) return;

    final path = result.files.single.path!;
    final file = File(path);

    String? title;
    String? artist;
    String? album;

    try {
      final metadata = readMetadata(file, getImage: false);
      title = metadata.title?.trim();
      artist = metadata.artist?.trim();
      album = metadata.album?.trim();
    } catch (_) {}

    setState(() {
      audioPath = path;
      audioName = result.files.single.name;

      titleController.text =
          title?.isNotEmpty == true
              ? title!
              : result.files.single.name.replaceAll(
                  RegExp(r'\.[^.]+$'),
                  '',
                );

      artistController.text = artist ?? '';
      albumName = album ?? '';
      lyricsController.clear();
      lyricsStatus = 'A preparar pesquisa da letra...';
      isLoading = true;
    });

    try {
      await player.setFilePath(path);
      await player.pause();

      if (!mounted) return;

      setState(() {
        isPlaying = false;
        isLoading = false;
      });

      if (titleController.text.isNotEmpty &&
          artistController.text.isNotEmpty) {
        await searchLyrics();
      } else {
        setState(() {
          lyricsStatus =
              'Confirma o título e o artista para pesquisar a letra.';
        });
      }
    } catch (_) {
      if (!mounted) return;

      setState(() {
        isLoading = false;
        lyricsStatus = 'Não foi possível abrir o ficheiro de áudio.';
      });
    }
  }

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
        headers: {
          'User-Agent': 'KM Shorts/1.0',
        },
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

          for (final item in results) {
            if (item['trackName'].toString().toLowerCase() ==
                    title.toLowerCase() &&
                item['artistName'].toString().toLowerCase() ==
                    artist.toLowerCase()) {
              track = item as Map<String, dynamic>;
              break;
            }
          }
        }
      }

      if (track == null) {
        setState(() {
          lyricsStatus =
              'Não encontrei a letra. Confirma os dados ou coloca a letra manualmente.';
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
          lyricsStatus = 'Letra sincronizada encontrada!';
        });
      } else if (plain.isNotEmpty) {
        lyricsController.text = plain;
        setState(() {
          lyricsStatus =
              'Letra encontrada sem sincronização.';
        });
      } else {
        setState(() {
          lyricsStatus = 'A música não tem letra disponível.';
        });
      }
    } catch (_) {
      setState(() {
        lyricsStatus =
            'Erro ao contactar LRCLIB. Tenta novamente.';
      });
    } finally {
      if (mounted) {
        setState(() {
          isLoading = false;
        });
      }
    }
  }

  Future<void> pickImage() async {
    final result = await FilePicker.platform.pickFiles(
      type: FileType.image,
      allowMultiple: false,
    );

    if (result == null || result.files.single.path == null) return;

    setState(() {
      imagePath = result.files.single.path!;
    });
  }

  Future<void> togglePlayback() async {
    if (audioPath == null) {
      showMessage('Importa primeiro uma música.');
      return;
    }

    try {
      if (player.playing) {
        await player.pause();
      } else {
        if (player.processingState == ProcessingState.completed) {
          await player.seek(Duration.zero);
        }

        await player.play();
      }

      if (mounted) {
        setState(() {
          isPlaying = player.playing;
        });
      }
    } catch (_) {
      showMessage('Erro ao reproduzir a música.');
    }
  }

  void showMessage(String message) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(message)),
    );
  }

  String formatDuration(Duration? duration) {
    if (duration == null) return '00:00';

    final minutes = duration.inMinutes;
    final seconds = duration.inSeconds % 60;

    return '${minutes.toString().padLeft(2, '0')}:'
        '${seconds.toString().padLeft(2, '0')}';
  }

  @override
  void dispose() {
    player.dispose();
    titleController.dispose();
    artistController.dispose();
    lyricsController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text(
          'KM SHORTS',
          style: TextStyle(
            fontWeight: FontWeight.w900,
            letterSpacing: 2,
            color: Color(0xFFCE91FF),
          ),
        ),
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh),
            tooltip: 'Limpar projeto',
            onPressed: () async {
              await player.stop();

              setState(() {
                audioPath = null;
                imagePath = null;
                audioName = 'Escolhe uma música';
                isPlaying = false;
                titleController.clear();
                artistController.clear();
                lyricsController.clear();
                lyricsStatus =
                    'Ainda não foi pesquisada nenhuma letra.';
              });
            },
          ),
        ],
      ),
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsets.all(18),
          children: [
            const Text(
              'CREATE YOUR MUSIC SHORT',
              style: TextStyle(
                fontWeight: FontWeight.bold,
                letterSpacing: 2,
                color: Color(0xFFCE91FF),
              ),
            ),

            const SizedBox(height: 18),

            Center(
              child: AspectRatio(
                aspectRatio: 9 / 16,
                child: Container(
                  constraints: const BoxConstraints(
                    maxWidth: 310,
                  ),
                  decoration: BoxDecoration(
                    color: const Color(0xFF17151F),
                    borderRadius: BorderRadius.circular(20),
                    border: Border.all(
                      color: const Color(0xFF55406B),
                    ),
                  ),
                  clipBehavior: Clip.antiAlias,
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      if (imagePath != null)
                        Image.file(
                          File(imagePath!),
                          fit: BoxFit.cover,
                        )
                      else
                        const DecoratedBox(
                          decoration: BoxDecoration(
                            gradient: LinearGradient(
                              colors: [
                                Color(0xFF302044),
                                Color(0xFF11111A),
                                Color(0xFF08080C),
                              ],
                              begin: Alignment.topLeft,
                              end: Alignment.bottomRight,
                            ),
                          ),
                          child: Center(
                            child: Icon(
                              Icons.music_note_rounded,
                              size: 100,
                              color: Color(0xFFB36BFF),
                            ),
                          ),
                        ),

                      const DecoratedBox(
                        decoration: BoxDecoration(
                          gradient: LinearGradient(
                            begin: Alignment.topCenter,
                            end: Alignment.bottomCenter,
                            colors: [
                              Colors.transparent,
                              Colors.black87,
                            ],
                          ),
                        ),
                      ),

                      Positioned(
                        left: 18,
                        right: 18,
                        bottom: 35,
                        child: Column(
                          children: [
                            Text(
                              titleController.text.isEmpty
                                  ? 'Título da música'
                                  : titleController.text,
                              textAlign: TextAlign.center,
                              maxLines: 2,
                              style: const TextStyle(
                                fontSize: 21,
                                fontWeight: FontWeight.w900,
                              ),
                            ),

                            const SizedBox(height: 5),

                            Text(
                              artistController.text.isEmpty
                                  ? 'Nome do artista'
                                  : artistController.text,
                              textAlign: TextAlign.center,
                              style: const TextStyle(
                                color: Colors.white70,
                              ),
                            ),

                            const SizedBox(height: 25),

                            Text(
                              lyricsController.text.isEmpty
                                  ? 'As tuas letras aparecem aqui'
                                  : lyricsController.text
                                      .split('\n')
                                      .where(
                                        (line) =>
                                            line.trim().isNotEmpty,
                                      )
                                      .take(3)
                                      .join('\n'),
                              textAlign: TextAlign.center,
                              maxLines: 3,
                              style: const TextStyle(
                                fontSize: 17,
                                height: 1.5,
                                fontWeight: FontWeight.bold,
                              ),
                            ),

                            const SizedBox(height: 20),

                            const Text(
                              'KM SHORTS',
                              style: TextStyle(
                                letterSpacing: 4,
                                fontSize: 10,
                                color: Color(0xFFCE91FF),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),

            const SizedBox(height: 22),

            Row(
              children: [
                Expanded(
                  child: OutlinedButton.icon(
                    onPressed: pickAudio,
                    icon: const Icon(Icons.audio_file),
                    label: const Text('MÚSICA'),
                  ),
                ),

                const SizedBox(width: 10),

                Expanded(
                  child: OutlinedButton.icon(
                    onPressed: pickImage,
                    icon: const Icon(Icons.image_outlined),
                    label: const Text('CAPA'),
                  ),
                ),
              ],
            ),

            const SizedBox(height: 18),

            Card(
              color: const Color(0xFF17151F),
              child: Padding(
                padding: const EdgeInsets.all(14),
                child: Column(
                  children: [
                    const Text(
                      'REPRODUÇÃO',
                      style: TextStyle(
                        color: Color(0xFFCE91FF),
                        fontWeight: FontWeight.bold,
                      ),
                    ),

                    const SizedBox(height: 8),

                    Text(
                      audioName,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),

                    Row(
                      children: [
                        IconButton.filled(
                          onPressed:
                              isLoading ? null : togglePlayback,
                          icon: Icon(
                            isPlaying
                                ? Icons.pause
                                : Icons.play_arrow,
                          ),
                        ),

                        Expanded(
                          child: StreamBuilder<Duration?>(
                            stream: player.durationStream,
                            builder: (context, snapshot) {
                              final duration =
                                  snapshot.data ?? Duration.zero;

                              return StreamBuilder<Duration>(
                                stream: player.positionStream,
                                builder: (context, positionSnapshot) {
                                  final position =
                                      positionSnapshot.data ??
                                          Duration.zero;

                                  final max = duration
                                      .inMilliseconds
                                      .toDouble();

                                  final value = max <= 0
                                      ? 0.0
                                      : position
                                          .inMilliseconds
                                          .toDouble()
                                          .clamp(0.0, max);

                                  return Column(
                                    children: [
                                      Slider(
                                        value: value,
                                        max: max <= 0 ? 1 : max,
                                        onChanged: max <= 0
                                            ? null
                                            : (v) {
                                                player.seek(
                                                  Duration(
                                                    milliseconds:
                                                        v.round(),
                                                  ),
                                                );
                                              },
                                      ),

                                      Row(
                                        mainAxisAlignment:
                                            MainAxisAlignment
                                                .spaceBetween,
                                        children: [
                                          Text(
                                            formatDuration(position),
                                          ),
                                          Text(
                                            formatDuration(duration),
                                          ),
                                        ],
                                      ),
                                    ],
                                  );
                                },
                              );
                            },
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ),

            const SizedBox(height: 22),

            const Text(
              'DETALHES DA MÚSICA',
              style: TextStyle(
                color: Color(0xFFCE91FF),
                fontWeight: FontWeight.bold,
              ),
            ),

            const SizedBox(height: 10),

            TextField(
              controller: titleController,
              onChanged: (_) => setState(() {}),
              decoration: const InputDecoration(
                labelText: 'Título',
                filled: true,
              ),
            ),

            const SizedBox(height: 10),

            TextField(
              controller: artistController,
              onChanged: (_) => setState(() {}),
              decoration: const InputDecoration(
                labelText: 'Artista',
                filled: true,
              ),
            ),

            const SizedBox(height: 12),

            Text(
              lyricsStatus,
              style: const TextStyle(
                color: Color(0xFFCE91FF),
              ),
            ),

            const SizedBox(height: 10),

            OutlinedButton.icon(
              onPressed: isLoading ? null : searchLyrics,
              icon: const Icon(Icons.search),
              label: const Text('PROCURAR LETRA'),
            ),

            const SizedBox(height: 22),

            const Text(
              'LETRAS DA MÚSICA',
              style: TextStyle(
                color: Color(0xFFCE91FF),
                fontWeight: FontWeight.bold,
              ),
            ),

            const SizedBox(height: 10),

            TextField(
              controller: lyricsController,
              minLines: 5,
              maxLines: 10,
              onChanged: (_) => setState(() {}),
              decoration: const InputDecoration(
                hintText: 'Coloca aqui as letras da música...',
                filled: true,
              ),
            ),

            const SizedBox(height: 18),

            SizedBox(
              height: 52,
              child: FilledButton.icon(
                onPressed: () {
                  showMessage(
                    'A exportação MP4 ainda não está implementada.',
                  );
                },
                icon: const Icon(Icons.movie_creation_outlined),
                label: const Text('CRIAR VÍDEO MP4'),
              ),
            ),

            const SizedBox(height: 25),
          ],
        ),
      ),
    );
  }
}
