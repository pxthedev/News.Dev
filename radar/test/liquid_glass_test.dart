import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:radar/widgets/liquid_glass.dart';
import 'package:radar/widgets/primitives.dart';
import 'package:radar/widgets/system.dart';

Widget _app(TargetPlatform platform, Widget child) => MaterialApp(
      theme: ThemeData(platform: platform),
      home: Scaffold(body: Center(child: child)),
    );

void main() {
  testWidgets('no iPhone a tab bar e os botões redondos são de vidro',
      (tester) async {
    await tester.pumpWidget(_app(
      TargetPlatform.iOS,
      Column(mainAxisSize: MainAxisSize.min, children: [
        FloatingTabBar(index: 0, onTap: (_) {}),
        const CircleButton(icon: Icons.ios_share, label: 'Compartilhar'),
      ]),
    ));
    expect(find.byType(LiquidGlass), findsNWidgets(2));
    expect(find.byType(BackdropFilter), findsNWidgets(2));
  });

  testWidgets('no Android a tab bar continua sólida', (tester) async {
    await tester.pumpWidget(
        _app(TargetPlatform.android, FloatingTabBar(index: 0, onTap: (_) {})));
    expect(find.byType(LiquidGlass), findsNothing);
  });

  testWidgets('tocar numa aba avisa o índice e anima sem erro', (tester) async {
    var selected = 0;
    await tester.pumpWidget(_app(
      TargetPlatform.iOS,
      StatefulBuilder(
        builder: (context, setState) => FloatingTabBar(
            index: selected, onTap: (i) => setState(() => selected = i)),
      ),
    ));
    await tester.tap(find.byIcon(Icons.bookmark_border));
    await tester.pumpAndSettle();
    expect(selected, 2);
  });
}
