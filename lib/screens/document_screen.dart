import 'dart:io';

import 'package:flutter/material.dart';
import 'package:google_mlkit_document_scanner/google_mlkit_document_scanner.dart';
import 'package:share_plus/share_plus.dart';

import '../services/content.dart';
import '../services/history_store.dart';
import '../theme.dart';
import '../widgets/common.dart';
import 'ocr_screen.dart';

class DocumentScreen extends StatefulWidget {
  const DocumentScreen({super.key});

  @override
  State<DocumentScreen> createState() => _DocumentScreenState();
}

class _DocumentScreenState extends State<DocumentScreen> {
  final DocumentScanner _scanner = DocumentScanner(
    options: DocumentScannerOptions(
      documentFormat: DocumentFormat.jpeg,
      mode: ScannerMode.full,
      pageLimit: 30,
      isGalleryImport: true,
    ),
  );
  final List<String> _pages = [];
  bool _busy = false;

  @override
  void dispose() {
    _scanner.close();
    super.dispose();
  }

  Future<void> _scan() async {
    setState(() => _busy = true);
    try {
      final result = await _scanner.scanDocument();
      final List<String> imgs = [...?result.images];
      if (imgs.isNotEmpty) {
        setState(() => _pages.addAll(imgs));
        HistoryStore.instance.add(HistoryKind.document,
            'بەڵگەنامە · ${imgs.length} لاپەڕە', format: 'DOC');
      }
    } catch (e) {
      final msg = e.toString().toLowerCase();
      if (mounted && !msg.contains('cancel')) {
        showSnack(context, 'سکان تەواو نەبوو: $e');
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _shareAll() async {
    if (_pages.isEmpty) return;
    await Share.shareXFiles(_pages.map((p) => XFile(p)).toList());
  }

  void _openPage(int i) {
    Navigator.of(context).push(fadeRoute(_PageViewer(
      pages: _pages,
      initial: i,
    )));
  }

  @override
  Widget build(BuildContext context) {
    return PageScaffold(
      title: 'سکانی بەڵگەنامە',
      actions: [
        if (_pages.isNotEmpty)
          IconButton(
            icon: const Icon(Icons.delete_sweep_rounded),
            onPressed: () => setState(_pages.clear),
          ),
      ],
      body: ListView(
        padding: const EdgeInsets.fromLTRB(20, 8, 20, 32),
        children: [
          FadeSlide(
            child: GlassCard(
              padding: const EdgeInsets.all(20),
              child: Column(
                children: [
                  const IconBadge(
                      icon: Icons.document_scanner_rounded,
                      gradient: AppColors.purpleGradient,
                      size: 70),
                  const SizedBox(height: 14),
                  const Text('سکانی پرۆفیشناڵی بەڵگەنامە',
                      style: TextStyle(fontSize: 18, fontWeight: FontWeight.w800)),
                  const SizedBox(height: 6),
                  const Text(
                    'دۆزینەوەی لێوار، بڕینی خۆکار، ڕاستکردنەوەی لاری و فلتەری ڕەنگ',
                    textAlign: TextAlign.center,
                    style: TextStyle(color: AppColors.muted, height: 1.5),
                  ),
                  const SizedBox(height: 18),
                  _busy
                      ? const CircularProgressIndicator(color: AppColors.cyan)
                      : GradientButton(
                          icon: Icons.add_a_photo_rounded,
                          label: _pages.isEmpty ? 'دەستپێکردنی سکان' : 'زیادکردنی لاپەڕە',
                          gradient: AppColors.purpleGradient,
                          onPressed: _scan,
                        ),
                ],
              ),
            ),
          ),
          if (_pages.isNotEmpty) ...[
            const SizedBox(height: 22),
            SectionTitle('لاپەڕەکان (${_pages.length})'),
            GridView.builder(
              shrinkWrap: true,
              physics: const NeverScrollableScrollPhysics(),
              itemCount: _pages.length,
              gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: 3,
                mainAxisSpacing: 10,
                crossAxisSpacing: 10,
                childAspectRatio: 0.72,
              ),
              itemBuilder: (_, i) => GestureDetector(
                onTap: () => _openPage(i),
                onLongPress: () => setState(() => _pages.removeAt(i)),
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(14),
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      Image.file(File(_pages[i]), fit: BoxFit.cover, cacheWidth: 300),
                      Positioned(
                        bottom: 6,
                        left: 6,
                        child: Container(
                          padding: const EdgeInsets.symmetric(
                              horizontal: 8, vertical: 2),
                          decoration: BoxDecoration(
                            gradient: AppColors.purpleGradient,
                            borderRadius: BorderRadius.circular(10),
                          ),
                          child: Text('${i + 1}',
                              style: const TextStyle(
                                  fontWeight: FontWeight.w800, fontSize: 12)),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
            const SizedBox(height: 6),
            const Text('بۆ سڕینەوەی لاپەڕەیەک پەنجەی لەسەر ڕابگرە',
                style: TextStyle(color: AppColors.muted, fontSize: 12)),
            const SizedBox(height: 16),
            Row(
              children: [
                Expanded(
                  child: GradientButton(
                    icon: Icons.text_snippet_rounded,
                    label: 'دەرهێنانی دەق',
                    gradient: AppColors.warmGradient,
                    onPressed: () => Navigator.of(context).push(fadeRoute(
                        OcrScreen(initialImagePaths: List.of(_pages)))),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: GradientButton(
                    icon: Icons.share_rounded,
                    label: 'ناردنی هەمووی',
                    onPressed: _shareAll,
                  ),
                ),
              ],
            ),
          ],
        ],
      ),
    );
  }
}

class _PageViewer extends StatefulWidget {
  final List<String> pages;
  final int initial;
  const _PageViewer({required this.pages, required this.initial});

  @override
  State<_PageViewer> createState() => _PageViewerState();
}

class _PageViewerState extends State<_PageViewer> {
  late final PageController _pc = PageController(initialPage: widget.initial);
  late int _index = widget.initial;

  @override
  void dispose() {
    _pc.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.black,
      appBar: AppBar(
        title: Text('لاپەڕە ${_index + 1} / ${widget.pages.length}'),
        actions: [
          IconButton(
            icon: const Icon(Icons.share_rounded),
            onPressed: () =>
                Share.shareXFiles([XFile(widget.pages[_index])]),
          ),
        ],
      ),
      body: PageView.builder(
        controller: _pc,
        itemCount: widget.pages.length,
        onPageChanged: (i) => setState(() => _index = i),
        itemBuilder: (_, i) => InteractiveViewer(
          maxScale: 5,
          child: Center(child: Image.file(File(widget.pages[i]))),
        ),
      ),
    );
  }
}
