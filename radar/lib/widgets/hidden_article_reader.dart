import 'dart:async';
import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:webview_flutter/webview_flutter.dart';

import '../services/article_text.dart';

/// Segunda tentativa do modo leitura, para veículos que bloqueiam pedidos fora
/// de um navegador (ex.: Band): carrega a página numa WebView invisível,
/// extrai os parágrafos da matéria e devolve em [onResult] (lista vazia se não
/// houver texto). A página nunca aparece para a pessoa.
class HiddenArticleReader extends StatefulWidget {
  const HiddenArticleReader(
      {super.key, required this.url, required this.onResult});

  final Uri url;
  final ValueChanged<List<String>> onResult;

  @override
  State<HiddenArticleReader> createState() => _HiddenArticleReaderState();
}

class _HiddenArticleReaderState extends State<HiddenArticleReader> {
  WebViewController? _controller;
  Timer? _giveUp;
  bool _done = false;
  int _progress = 0;

  @override
  void initState() {
    super.initState();
    // Sem WebView (testes, plataforma sem suporte): não há o que tentar.
    if (WebViewPlatform.instance == null) {
      _done = true;
      WidgetsBinding.instance
          .addPostFrameCallback((_) => widget.onResult(const []));
      return;
    }
    _controller = WebViewController()
      ..setJavaScriptMode(JavaScriptMode.unrestricted)
      ..setNavigationDelegate(NavigationDelegate(
        onProgress: (value) => _progress = value,
        onPageFinished: (_) => _extract(),
        onWebResourceError: (error) {
          if (error.isForMainFrame ?? true) _finish(const []);
        },
        // Só páginas web; esquemas como intent:// e market:// ficam de fora.
        onNavigationRequest: (request) {
          final uri = Uri.tryParse(request.url);
          final web =
              uri != null && (uri.scheme == 'https' || uri.scheme == 'http');
          return web ? NavigationDecision.navigate : NavigationDecision.prevent;
        },
      ))
      ..loadRequest(widget.url);
    // Página que nunca termina de carregar (anúncios): tenta com o que veio.
    _giveUp = Timer(const Duration(seconds: 20), () => _extract(last: true));
  }

  @override
  void dispose() {
    _giveUp?.cancel();
    super.dispose();
  }

  Future<void> _extract({bool last = false}) async {
    if (_done) return;
    var paragraphs = const <String>[];
    try {
      var result = await _controller!
          .runJavaScriptReturningResult(ArticleText.extractScript());
      // Android devolve a string do JSON entre aspas; iOS, a string pura.
      if (result is String) result = jsonDecode(result);
      if (result is String) result = jsonDecode(result);
      if (result is List) paragraphs = result.whereType<String>().toList();
    } on Object {
      paragraphs = const [];
    }
    // Sem texto e a página ainda carregando: espera o fim ou o prazo.
    if (paragraphs.isEmpty && !last && _progress < 100) return;
    _finish(paragraphs);
  }

  void _finish(List<String> paragraphs) {
    if (_done) return;
    _done = true;
    _giveUp?.cancel();
    if (paragraphs.isNotEmpty) {
      ArticleText.instance.remember(widget.url, paragraphs);
    }
    widget.onResult(paragraphs);
  }

  @override
  Widget build(BuildContext context) {
    final controller = _controller;
    if (controller == null) return const SizedBox.shrink();
    // Precisa estar na árvore (com tamanho) para a página carregar.
    return IgnorePointer(
      child: Opacity(
        opacity: 0,
        child: SizedBox(
          width: 360,
          height: 2,
          child: WebViewWidget(controller: controller),
        ),
      ),
    );
  }
}
