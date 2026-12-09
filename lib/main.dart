
import 'package:flutter/material.dart';

void main() {
  runApp(const KMShortsApp());
}

class KMShortsApp extends StatelessWidget {
  const KMShortsApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'KM Shorts',
      theme: ThemeData.dark().copyWith(
        scaffoldBackgroundColor: const Color(0xFF09090D),
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFFB58AFF),
          brightness: Brightness.dark,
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
  final titleController = TextEditingController(text: 'Adela');
  final artistController = TextEditingController(text: 'Nicole Kidman');
  final lyricsController = TextEditingController(
    text: 'Write your lyrics here...\n\nAdd each line and prepare the timing.',
  );

  bool playing = false;

  @override
  void dispose() {
    titleController.dispose();
    artistController.dispose();
    lyricsController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        backgroundColor: const Color(0xFF09090D),
        title: const Row(
          children: [
            Text(
              'KM',
              style: TextStyle(
                fontWeight: FontWeight.w900,
                color: Color(0xFFB58AFF),
                fontSize: 25,
              ),
            ),
            SizedBox(width: 8),
            Text(
              'SHORTS',
              style: TextStyle(
                fontWeight: FontWeight.w700,
                letterSpacing: 2,
                fontSize: 15,
              ),
            ),
          ],
        ),
        actions: [
          IconButton(
            onPressed: () {},
            icon: const Icon(Icons.settings_outlined),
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
                color: Color(0xFFB58AFF),
                fontSize: 11,
                letterSpacing: 2,
                fontWeight: FontWeight.bold,
              ),
            ),
            const SizedBox(height: 8),
            const Text(
              'O teu próximo vídeo começa aqui.',
              style: TextStyle(
                fontSize: 22,
                fontWeight: FontWeight.bold,
              ),
            ),
            const SizedBox(height: 20),

            // VERTICAL VIDEO PREVIEW
            Center(
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 310),
                child: AspectRatio(
                  aspectRatio: 9 / 16,
                  child: Container(
                    decoration: BoxDecoration(
                      borderRadius: BorderRadius.circular(22),
                      gradient: const LinearGradient(
                        begin: Alignment.topLeft,
                        end: Alignment.bottomRight,
                        colors: [
                          Color(0xFF49375D),
                          Color(0xFF17131F),
                          Color(0xFF08080C),
                        ],
                      ),
                      border: Border.all(
                        color: Colors.white.withOpacity(0.12),
                      ),
                    ),
                    child: Stack(
                      alignment: Alignment.center,
                      children: [
                        Positioned(
                          top: 24,
                          child: Text(
                            'KM SHORTS',
                            style: TextStyle(
                              color: Colors.white.withOpacity(0.55),
                              fontSize: 10,
                              letterSpacing: 4,
                              fontWeight: FontWeight.bold,
                            ),
                          ),
                        ),
                        Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            Container(
                              width: 174,
                              height: 174,
                              decoration: BoxDecoration(
                                shape: BoxShape.circle,
                                gradient: const RadialGradient(
                                  colors: [
                                    Color(0xFF77717F),
                                    Color(0xFF29252F),
                                    Color(0xFF08080A),
                                  ],
                                  stops: [0.08, 0.3, 1],
                                ),
                                border: Border.all(
                                  color: Colors.white24,
                                  width: 2,
                                ),
                                boxShadow: [
                                  BoxShadow(
                                    color: const Color(0xFFB58AFF)
                                        .withOpacity(0.25),
                                    blurRadius: 35,
                                  ),
                                ],
                              ),
                              child: Center(
                                child: Container(
                                  width: 48,
                                  height: 48,
                                  decoration: const BoxDecoration(
                                    shape: BoxShape.circle,
                                    color: Color(0xFFB58AFF),
                                  ),
                                  child: const Icon(
                                    Icons.music_note,
                                    color: Colors.black,
                                    size: 25,
                                  ),
                                ),
                              ),
                            ),
                            const SizedBox(height: 35),
                            Text(
                              titleController.text,
                              style: const TextStyle(
                                fontSize: 24,
                                fontWeight: FontWeight.bold,
                              ),
                              textAlign: TextAlign.center,
                            ),
                            const SizedBox(height: 5),
                            Text(
                              artistController.text,
                              style: const TextStyle(
                                fontSize: 14,
                                color: Colors.white70,
                              ),
                            ),
                            const SizedBox(height: 28),
                            const Text(
                              'Your lyrics will appear here',
                              style: TextStyle(
                                fontSize: 13,
                                color: Color(0xFFE4D5FF),
                              ),
                              textAlign: TextAlign.center,
                            ),
                          ],
                        ),
                        Positioned(
                          bottom: 20,
                          child: Text(
                            '9:16  •  YOUTUBE SHORTS',
                            style: TextStyle(
                              color: Colors.white.withOpacity(0.5),
                              fontSize: 9,
                              letterSpacing: 1.5,
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),

            const SizedBox(height: 20),

            // PLAYBACK CONTROL
            Center(
              child: IconButton.filled(
                onPressed: () {
                  setState(() {
                    playing = !playing;
                  });
                },
                icon: Icon(
                  playing ? Icons.pause : Icons.play_arrow,
                ),
                iconSize: 30,
                style: IconButton.styleFrom(
                  backgroundColor: const Color(0xFFB58AFF),
                  foregroundColor: Colors.black,
                  minimumSize: const Size(58, 58),
                ),
              ),
            ),

            const SizedBox(height: 28),
            const Text(
              'MUSIC INFORMATION',
              style: TextStyle(
                color: Color(0xFFB58AFF),
                fontWeight: FontWeight.bold,
                letterSpacing: 1.5,
              ),
            ),
            const SizedBox(height: 14),

            TextField(
              controller: titleController,
              decoration: const InputDecoration(
                labelText: 'Song title',
                prefixIcon: Icon(Icons.music_note),
                border: OutlineInputBorder(),
              ),
              onChanged: (_) => setState(() {}),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: artistController,
              decoration: const InputDecoration(
                labelText: 'Artist',
                prefixIcon: Icon(Icons.person_outline),
                border: OutlineInputBorder(),
              ),
              onChanged: (_) => setState(() {}),
            ),

            const SizedBox(height: 25),
            const Text(
              'LYRICS',
              style: TextStyle(
                color: Color(0xFFB58AFF),
                fontWeight: FontWeight.bold,
                letterSpacing: 1.5,
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: lyricsController,
              maxLines: 7,
              decoration: const InputDecoration(
                hintText: 'Write your lyrics...',
                alignLabelWithHint: true,
                border: OutlineInputBorder(),
              ),
            ),

            const SizedBox(height: 25),
            Container(
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                color: const Color(0xFF191720),
                borderRadius: BorderRadius.circular(16),
              ),
              child: const Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    'NEXT FEATURES',
                    style: TextStyle(
                      color: Color(0xFFB58AFF),
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                  SizedBox(height: 12),
                  FeatureRow(
                    icon: Icons.image_outlined,
                    text: 'Import album artwork',
                  ),
                  FeatureRow(
                    icon: Icons.audio_file_outlined,
                    text: 'Import music audio',
                  ),
                  FeatureRow(
                    icon: Icons.lyrics_outlined,
                    text: 'Synchronize lyrics',
                  ),
                  FeatureRow(
                    icon: Icons.movie_creation_outlined,
                    text: 'Export clean MP4 video',
                  ),
                ],
              ),
            ),
            const SizedBox(height: 25),
          ],
        ),
      ),
    );
  }
}

class FeatureRow extends StatelessWidget {
  final IconData icon;
  final String text;

  const FeatureRow({
    super.key,
    required this.icon,
    required this.text,
  });

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 7),
      child: Row(
        children: [
          Icon(icon, color: const Color(0xFFB58AFF), size: 21),
          const SizedBox(width: 12),
          Text(text, style: const TextStyle(color: Colors.white70)),
        ],
      ),
    );
  }
}
