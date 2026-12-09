
import 'package:flutter_test/flutter_test.dart';
import 'package:km_shorts/main.dart';

void main() {
  testWidgets('KM Shorts app opens', (WidgetTester tester) async {
    await tester.pumpWidget(const KMShortsApp());

    expect(find.text('SHORTS'), findsOneWidget);
    expect(find.text('CREATE YOUR MUSIC SHORT'), findsOneWidget);
  });
}
