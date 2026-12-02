import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:radar/data/mock_repository.dart';
import 'package:radar/data/models.dart';
import 'package:radar/state/app_state.dart';
import 'package:radar/widgets/confirm_read_button.dart';

void main() {
  testWidgets('só a leitura confirmada conta para sequência e furos',
      (tester) async {
    final state = AppState(repo: MockRepository());
    state.week = const WeeklyStats(
        scoops: 0,
        streakDays: 0,
        avgLeadMinutes: 0,
        perDay: [0, 0, 0, 0, 0, 0, 0]);
    await tester.pumpWidget(AppScope(
      state: state,
      child: const MaterialApp(
        locale: Locale('pt', 'BR'),
        supportedLocales: [Locale('pt', 'BR')],
        localizationsDelegates: GlobalMaterialLocalizations.delegates,
        home: Scaffold(body: ConfirmReadButton(articleId: 'qualquer')),
      ),
    ));
    await tester.pump();
    expect(find.text('Li esta notícia'), findsOneWidget);
    expect(state.week.streakDays, 0);

    await tester.tap(find.text('Li esta notícia'));
    await tester.pump();
    expect(find.text('Leitura confirmada'), findsOneWidget);
    expect(state.isReadConfirmed('qualquer'), isTrue);
    expect(state.week.streakDays, 1);
    expect(state.week.perDay.reduce((a, b) => a + b), 1);

    // Confirmar de novo a mesma matéria não soma outra vez.
    await state.confirmRead('qualquer');
    expect(state.week.perDay.reduce((a, b) => a + b), 1);
    await tester.pump(const Duration(seconds: 4));
  });
}
