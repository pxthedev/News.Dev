import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:radar/data/models.dart';
import 'package:radar/widgets/news.dart';

/// Nos testes toda requisição HTTP volta 400, então toda foto "falha".
void main() {
  Widget thumbnail(List<String> urls) => MaterialApp(
        home: Center(
          child: Thumbnail(category: NewsCategory.chips, imageUrls: urls),
        ),
      );

  String? shownUrl(WidgetTester tester) {
    final images = find.byType(Image);
    if (images.evaluate().isEmpty) return null;
    // Com cacheWidth, a NetworkImage vem dentro de um ResizeImage.
    final provider = tester.widget<Image>(images).image as ResizeImage;
    return (provider.imageProvider as NetworkImage).url;
  }

  Future<void> pumpWhile(WidgetTester tester, bool Function() waiting) async {
    for (var i = 0; i < 50 && waiting(); i++) {
      await tester.pump(const Duration(milliseconds: 20));
    }
  }

  testWidgets('foto que falha dá lugar à segunda opção e, por fim, ao ícone',
      (tester) async {
    const first = 'https://img.example.com/leve.jpg';
    const second = 'https://img.example.com/original.jpg';
    await tester.pumpWidget(thumbnail(const [first, second]));
    expect(shownUrl(tester), first);
    expect(find.byIcon(NewsCategory.chips.icon), findsNothing);

    await pumpWhile(tester, () => shownUrl(tester) == first);
    expect(shownUrl(tester), second);

    await pumpWhile(tester, () => shownUrl(tester) == second);
    expect(find.byType(Image), findsNothing);
    expect(find.byIcon(NewsCategory.chips.icon), findsOneWidget);
  });

  testWidgets('sem foto mostra o ícone da categoria direto', (tester) async {
    await tester.pumpWidget(thumbnail(const []));
    expect(find.byType(Image), findsNothing);
    expect(find.byIcon(NewsCategory.chips.icon), findsOneWidget);
  });
}
