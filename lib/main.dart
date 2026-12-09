import 'dart:convert';
import 'package:audio_metadata_reader/audio_metadata_reader.dart';
import 'package:http/http.dart' as http;
import 'dart:io';
import 'package:flutter/material.dart';
import 'package:file_picker/file_picker.dart';
import 'package:just_audio/just_audio.dart';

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
  final AudioPlayer _player = AudioPlayer();
  final TextEditingController _titleController =
      TextEditingController();
  final TextEditingController _artistController =
      TextEditingController();
  final TextEditingController _lyricsController =
      TextEditingController();
  String _albumName = '';
String _lyricsStatus = 'Ainda não foi pesquisada nenhuma letra.';

  String? _audioPath;
  String? _imagePath;
  String _audioName = 'Escolhe uma música';
  bool _isPlaying = false;
  bool _isLoading = false;

  Future<void> _pickAudio() async {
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

  // Ler os metadados do ficheiro M4A.
  try {
    final metadata = readMetadata(file, getImage: false);
    title = metadata.title?.trim();
    artist = metadata.artist?.trim();
    album = metadata.album?.trim();
  } catch (_) {
    // O ficheiro pode não ter metadados.
  }

  setState(() {
    _audioPath = path;
    _audioName = result.files.single.name;
    _isLoading = true;

    _titleController.text =
        (title != null && title.isNotEmpty)
            ? title
            : result.files.single.name.replaceAll(
                RegExp(r'\.[^.]+$'),
                '',
              );

    if (artist != null && artist.isNotEmpty) {
      _artistController.text = artist;
    } else {
      _artistController.clear();
    }

    _albumName = album ?? '';
    _lyricsController.clear();
    _lyricsStatus = 'A preparar pesquisa da letra...';
  });

  try {
    await _player.setFilePath(path);
    await _player.pause();

    if (mounted) {
      setState(() {
        _isPlaying = false;
        _isLoading = false;
      });
    }

    if (_titleController.text.trim().isNotEmpty &&
        _artistController.text.trim().isNotEmpty) {
      await _searchLyrics();
    } else {
      setState(() {
        _lyricsStatus =
            'Não encontrei todos os dados. Confirma o título e o artista.';
      });
    }
  } catch (_) {
    if (mounted) {
      setState(() {
        _isLoading = false;
        _lyricsStatus = 'Não foi possível abrir o ficheiro de áudio.';
      });
    }
  }
}

  
Future<void> _searchLyrics() async {
  final title = _titleController.text.trim();
  final artist = _artistController.text.trim();

  if (title.isEmpty || artist.isEmpty) {
    _showMessage('Indica o título e o artista.');
    return;
  }

  setState(() {
    _isLoading = true;
    _lyricsStatus = 'A procurar letras no LRCLIB...';
  });

  final headers = {
    'User-Agent': 'KM Shorts/1.0 (https://github.com/kabanamaster2026-commits/Aplica-o-Android-para-criar-YouTube-Shorts-musicais)',
  };

  try {
    final duration = _player.duration;
    final parameters = <String, String>{
      'track_name': title,
      'artist_name': artist,
    };

    if (_albumName.trim().isNotEmpty) {
      parameters['album_name'] = _albumName.trim();
    }

    if (duration != null && duration.inSeconds > 0) {
      parameters['duration'] = duration.inSeconds.toString();
    }

    final url = Uri.https(
      'lrclib.net',
      '/api/get',
      parameters,
    );

    var response = await http
        .get(url, headers: headers)
        .timeout(const Duration(seconds: 20));

    Map<String, dynamic>? track;

    if (response.statusCode == 200) {
      track = jsonDecode(response.body) as Map<String, dynamic>;
    } else if (response.statusCode == 404) {
      // Segunda tentativa: pesquisa mais abrangente.
      final searchUrl = Uri.https(
        'lrclib.net',
        '/api/search',
        {'q': '$title $artist'},
      );

      final searchResponse = await http
          .get(searchUrl, headers: headers)
          .timeout(const Duration(seconds: 20));

      if (searchResponse.statusCode == 200) {
        final results = jsonDecode(searchResponse.body) as List;

        final matching = results.where((item) {
          final itemTitle =
              (item['trackName'] ?? '').toString().trim().toLowerCase();
          final itemArtist =
              (item['artistName'] ?? '').toString().trim().toLowerCase();

          if (itemTitle != title.toLowerCase() ||
              itemArtist != artist.toLowerCase()) {
            return false;
          }

          if (duration != null && duration.inSeconds > 0) {
            final itemDuration =
                (item['duration'] as num?)?.toDouble();

            if (itemDuration != null &&
                (itemDuration - duration.inSeconds).abs() > 2) {
              return false;
            }
          }

          return true;
        }).toList();

        if (matching.isNotEmpty) {
          track = matching.first as Map<String, dynamic>;
        }
      }
    }

    if (track == null) {
      if (mounted) {
        setState(() {
          _lyricsStatus =
              'Não encontrei esta música. Confirma os dados ou envia a letra.';
        });
      }
      return;
    }

    final synced = (track['syncedLyrics'] ?? '').toString().trim();
    final plain = (track['plainLyrics'] ?? '').toString().trim();

    if (synced.isNotEmpty) {
      _lyricsController.text = synced;

      if (mounted) {
        setState(() {
          _lyricsStatus = 'Letra sincronizada encontrada!';
        });
      }
    } else if (plain.isNotEmpty) {
      _lyricsController.text = plain;

      if (mounted) {
        setState(() {
          _lyricsStatus =
              'Letra encontrada, mas sem sincronização. Será necessário ajustar os tempos.';
        });
      }
    } else {
      if (mounted) {
        setState(() {
          _lyricsStatus =
              'A música foi encontrada, mas não tem letra disponível.';
        });
      }
    }
  } catch (_) {
    if (mounted) {
      setState(() {
        _lyricsStatus =
            'Não foi possível contactar o LRCLIB. Tenta novamente.';
      });
    }
  } finally {
    if (mounted) {
      setState(() => _isLoading = false);
    }
  }
}



  Future<void> _pickImage() async {
    final result = await FilePicker.platform.pickFiles(
      type: FileType.image,
    );

    if (result == null || result.files.single.path == null) return;

    setState(() {
      _imagePath = result.files.single.path!;
    });
  }

  Future<void> _togglePlayback() async {
    if (_audioPath == null) {
      _showMessage('Importa primeiro uma música.');
      return;
    }

    try {
      if (_player.playing) {
        await _player.pause();
      } else {
        if (_player.processingState == ProcessingState.completed) {
          await _player.seek(Duration.zero);
        }
        await _player.play();
      }
      if (mounted) {
        setState(() => _isPlaying = _player.playing);
      }
    } catch (e) {
      _showMessage('Erro ao reproduzir a música.');
    }
  }

  void _showMessage(String message) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(message)),
    );
  }

  String _formatDuration(Duration? duration) {
    if (duration == null) return '00:00';
    final minutes = duration.inMinutes;
    final seconds = duration.inSeconds % 60;
    return '${minutes.toString().padLeft(2, '0')}:'
        '${seconds.toString().padLeft(2, '0')}';
  }

  @override
  void dispose() {
    _player.dispose();
    _titleController.dispose();
    _artistController.dispose();
    _lyricsController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Row(
          children: [
            Text(
              'KM',
              style: TextStyle(
                fontWeight: FontWeight.w900,
                letterSpacing: 1.5,
                color: Color(0xFFCE91FF),
              ),
            ),
            SizedBox(width: 7),
            Text(
              'SHORTS',
              style: TextStyle(
                fontWeight: FontWeight.w800,
                letterSpacing: 2,
              ),
            ),
          ],
        ),
        actions: [
          IconButton(
            tooltip: 'Limpar projeto',
            onPressed: () async {
              await _player.stop();
              setState(() {
                _audioPath = null;
                _imagePath = null;
                _audioName = 'Escolhe uma música';
                _isPlaying = false;
                _titleController.clear();
                _artistController.clear();
                _lyricsController.clear();
              });
            },
            icon: const Icon(Icons.refresh),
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
                fontSize: 13,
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
                  constraints: const BoxConstraints(maxWidth: 310),
                  decoration: BoxDecoration(
                    color: const Color(0xFF17151F),
                    borderRadius: BorderRadius.circular(22),
                    border: Border.all(
                      color: const Color(0xFF55406B),
                    ),
                  ),
                  clipBehavior: Clip.antiAlias,
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      if (_imagePath != null)
                        Image.file(
                          File(_imagePath!),
                          fit: BoxFit.cover,
                        )
                      else
                        const DecoratedBox(
                          decoration: BoxDecoration(
                            gradient: LinearGradient(
                              begin: Alignment.topLeft,
                              end: Alignment.bottomRight,
                              colors: [
                                Color(0xFF302044),
                                Color(0xFF11111A),
                                Color(0xFF08080C),
                              ],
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
                      DecoratedBox(
                        decoration: BoxDecoration(
                          gradient: LinearGradient(
                            begin: Alignment.topCenter,
                            end: Alignment.bottomCenter,
                            colors: [
                              Colors.transparent,
                              Colors.black.withValues(alpha: 0.15),
                              Colors.black.withValues(alpha: 0.88),
                            ],
                          ),
                        ),
                      ),
                      Positioned(
                        left: 18,
                        right: 18,
                        bottom: 35,
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.center,
                          children: [
                            Text(
                              _titleController.text.isEmpty
                                  ? 'Título da música'
                                  : _titleController.text,
                              textAlign: TextAlign.center,
                              maxLines: 2,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(
                                fontSize: 21,
                                fontWeight: FontWeight.w900,
                                shadows: [
                                  Shadow(
                                    blurRadius: 8,
                                    color: Colors.black,
                                  ),
                                ],
                              ),
                            ),
                            const SizedBox(height: 5),
                            Text(
                              _artistController.text.isEmpty
                                  ? 'Nome do artista'
                                  : _artistController.text,
                              textAlign: TextAlign.center,
                              style: const TextStyle(
                                fontSize: 14,
                                color: Colors.white70,
                              ),
                            ),
                            const SizedBox(height: 25),
                            Text(
                              _lyricsController.text.isEmpty
                                  ? 'As tuas letras aparecem aqui'
                                  : _lyricsController.text
                                      .split('\n')
                                      .where((line) => line.trim().isNotEmpty)
                                      .take(3)
                                      .join('\n'),
                              textAlign: TextAlign.center,
                              maxLines: 3,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(
                                fontSize: 17,
                                height: 1.5,
                                fontWeight: FontWeight.bold,
                                shadows: [
                                  Shadow(
                                    blurRadius: 8,
                                    color: Colors.black,
                                  ),
                                ],
                              ),
                            ),
                            const SizedBox(height: 20),
                            const Text(
                              'KM SHORTS',
                              style: TextStyle(
                                letterSpacing: 4,
                                fontSize: 10,
                                fontWeight: FontWeight.bold,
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
                  child: _actionButton(
                    icon: Icons.audio_file,
                    label: 'MÚSICA',
                    onTap: _pickAudio,
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: _actionButton(
                    icon: Icons.image_outlined,
                    label: 'CAPA',
                    onTap: _pickImage,
                  ),
                ),
              ],
            ),

            const SizedBox(height: 12),

            Container(
              padding: const EdgeInsets.all(14),
              decoration: BoxDecoration(
                color: const Color(0xFF17151F),
                borderRadius: BorderRadius.circular(14),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    'REPRODUÇÃO',
                    style: TextStyle(
                      fontSize: 11,
                      letterSpacing: 1.5,
                      color: Color(0xFFCE91FF),
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text(
                    _audioName,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                  const SizedBox(height: 10),
                  Row(
                    children: [
                      IconButton.filled(
                        onPressed: _isLoading ? null : _togglePlayback,
                        icon: Icon(
                          _isPlaying
                              ? Icons.pause_rounded
                              : Icons.play_arrow_rounded,
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: StreamBuilder<Duration?>(
                          stream: _player.durationStream,
                          builder: (context, snapshot) {
                            final duration = snapshot.data ??
                                Duration.zero;
                            return StreamBuilder<Duration>(
                              stream: _player.positionStream,
                              builder: (context, positionSnapshot) {
                                final position =
                                    positionSnapshot.data ??
                                        Duration.zero;
                                final max = duration.inMilliseconds
                                    .toDouble();
                                final value = max <= 0
                                    ? 0.0
                                    : position.inMilliseconds
                                        .toDouble()
                                        .clamp(0.0, max);

                                return Column(
                                  children: [
                                    Slider(
                                      value: value,
                                      max: max <= 0 ? 1 : max,
                                      onChanged: max <= 0
                                          ? null
                                          : (newValue) {
                                              _player.seek(
                                                Duration(
                                                  milliseconds:
                                                      newValue.round(),
                                                ),
                                              );
                                            },
                                    ),
                                    Row(
                                      mainAxisAlignment:
                                          MainAxisAlignment.spaceBetween,
                                      children: [
                                        Text(
                                          _formatDuration(position),
                                          style: const TextStyle(
                                            fontSize: 11,
                                            color: Colors.white60,
                                          ),
                                        ),
                                        Text(
                                          _formatDuration(duration),
                                          style: const TextStyle(
                                            fontSize: 11,
                                            color: Colors.white60,
                                          ),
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

            const SizedBox(height: 22),

            _sectionTitle('DETALHES DA MÚSICA'),
            const SizedBox(height: 10),
            _textField(
              controller: _titleController,
              label: 'Título',
              icon: Icons.music_note,
            ),
            const SizedBox(height: 10),
            _textField(
              controller: _artistController,
              label: 'Artista',
              icon: Icons.person_outline,
            ),

            
const SizedBox(height: 12),

Text(
  _lyricsStatus,
  style: const TextStyle(
    color: Color(0xFFCE91FF),
    fontSize: 12,
  ),
),

const SizedBox(height: 10),

SizedBox(
  width: double.infinity,
  child: OutlinedButton.icon(
    onPressed: _isLoading ? null : _searchLyrics,
    icon: const Icon(Icons.search),
    label: const Text('PROCURAR LETRA'),
  ),
),

const SizedBox(height: 18),


            const SizedBox(height: 22),

            _sectionTitle('LETRAS DA MÚSICA'),
            const SizedBox(height: 10),
            TextField(
              controller: _lyricsController,
              minLines: 5,
              maxLines: 10,
              onChanged: (_) => setState(() {}),
              decoration: InputDecoration(
                hintText: 'Coloca aqui as letras da música...',
                filled: true,
                fillColor: const Color(0xFF17151F),
                border: OutlineInputBorder(
                  borderRadius: BorderRadius.circular(14),
                  borderSide: BorderSide.none,
                ),
              ),
            ),

            const SizedBox(height: 18),

            SizedBox(
              height: 52,
              child: FilledButton.icon(
                onPressed: () => _showMessage(
                  'A exportação MP4 será adicionada na próxima etapa.',
                ),
                icon: const Icon(Icons.movie_creation_outlined),
                label: const Text(
                  'CRIAR VÍDEO MP4',
                  style: TextStyle(
                    fontWeight: FontWeight.bold,
                    letterSpacing: 1,
                  ),
                ),
                style: FilledButton.styleFrom(
                  backgroundColor: const Color(0xFF9B55DB),
                ),
              ),
            ),
            const SizedBox(height: 25),
          ],
        ),
      ),
    );
  }

  Widget _sectionTitle(String title) {
    return Text(
      title,
      style: const TextStyle(
        fontSize: 12,
        fontWeight: FontWeight.bold,
        letterSpacing: 1.5,
        color: Color(0xFFCE91FF),
      ),
    );
  }

  Widget _textField({
    required TextEditingController controller,
    required String label,
    required IconData icon,
  }) {
    return TextField(
      controller: controller,
      onChanged: (_) => setState(() {}),
      decoration: InputDecoration(
        labelText: label,
        prefixIcon: Icon(icon),
        filled: true,
        fillColor: const Color(0xFF17151F),
        border: OutlineInputBorder(
          borderRadius: BorderRadius.circular(14),
          borderSide: BorderSide.none,
        ),
      ),
    );
  }

  Widget _actionButton({
    required IconData icon,
    required String label,
    required VoidCallback onTap,
  }) {
    return SizedBox(
      height: 54,
      child: OutlinedButton.icon(
        onPressed: onTap,
        icon: Icon(icon),
        label: Text(
          label,
          style: const TextStyle(
            fontWeight: FontWeight.bold,
            fontSize: 12,
          ),
        ),
        style: OutlinedButton.styleFrom(
          foregroundColor: const Color(0xFFCE91FF),
          side: const BorderSide(color: Color(0xFF55406B)),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(13),
          ),
        ),
      ),
    );
  }
}
