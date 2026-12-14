import 'dart:io';

import 'package:flutter/material.dart';
import 'package:google_mlkit_text_recognition/google_mlkit_text_recognition.dart';
import 'package:image_picker/image_picker.dart';
import 'package:share_plus/share_plus.dart';

import '../services/content.dart';
import '../services/history_store.dart';
import '../services/tesseract_ocr.dart';
import '../theme.dart';
import '../widgets/common.dart';
import 'generate_screen.dart';

class OcrScreen extends StatefulWidget {
  final List<String>? initialImagePaths;
  const OcrScreen({super.key, this.initialImagePaths});

  @override
  State<OcrScreen> createState() => _OcrScreenState();
}

class _OcrLang {
  final String id; // 'mlkit' or a Tesseract language string
  final String label;
  const _OcrLang(this.id, this.label);
}

const _langs = [
  _OcrLang('ckb', 'کوردی'),
  _OcrLang('ckb+eng', 'کوردی + English'),
  _OcrLang('ara', 'عەرەبی'),
  _OcrLang('mlkit', 'English / لاتینی'),
];

class _OcrScreenState extends State<OcrScreen> {
  String _lang = 'ckb';
  List<String> _lastPaths = [];
  final TextRecognizer _recognizer =
      TextRecognizer(script: TextRecognitionScript.latin);
  final TextEditingController _text = TextEditingController();
  String? _imagePath;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    final paths = widget.initialImagePaths;
    if (paths != null && paths.isNotEmpty) {
      WidgetsBinding.instance.addPostFrameCallback((_) => _process(paths));
    }
  }

  @override
  void dispose() {
    _recognizer.close();
    _text.dispose();
    super.dispose();
  }

  Future<void> _pick(ImageSource src) async {
    try {
      final x = await ImagePicker().pickImage(source: src, imageQuality: 95);
      if (x == null) return;
      await _process([x.path]);
    } catch (e) {
      if (mounted) showSnack(context, 'هەڵە: $e');
    }
  }

  Future<void> _process(List<String> paths) async {
    setState(() {
      _imagePath = paths.first;
      _lastPaths = paths;
      _busy = true;
    });
    try {
      final parts = <String>[];
      for (var i = 0; i < paths.length; i++) {
        final String t;
        if (_lang == 'mlkit') {
          final result =
              await _recognizer.processImage(InputImage.fromFilePath(paths[i]));
          t = result.text.trim();
        } else {
          t = await TesseractOcr.recognize(paths[i], _lang);
        }
        if (paths.length > 1) {
          parts.add('— لاپەڕە ${i + 1} —\n$t');
        } else {
          parts.add(t);
        }
      }
      final all = parts.join('\n\n').trim();
      _text.text = all;
      if (all.isEmpty) {
        if (mounted) showSnack(context, 'هیچ نووسینێک نەدۆزرایەوە');
      } else {
        HistoryStore.instance.add(HistoryKind.ocr, all);
      }
    } catch (e) {
      if (mounted) showSnack(context, 'هەڵە لە ناسینەوەی دەق: $e');
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return PageScaffold(
      title: 'وێنە بۆ دەق',
      body: ListView(
        padding: const EdgeInsets.fromLTRB(20, 8, 20, 32),
        children: [
          FadeSlide(child: _preview()),
          const SizedBox(height: 14),
          FadeSlide(
            delay: 80,
            child: Row(
              children: [
                Expanded(
                  child: GradientButton(
                    icon: Icons.photo_camera_rounded,
                    label: 'کامێرا',
                    gradient: AppColors.warmGradient,
                    onPressed: _busy ? null : () => _pick(ImageSource.camera),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: GradientButton(
                    icon: Icons.photo_library_rounded,
                    label: 'گەلەری',
                    onPressed: _busy ? null : () => _pick(ImageSource.gallery),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 18),
          FadeSlide(
            delay: 120,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const SectionTitle('زمانی نووسین'),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [for (final l in _langs) _langChip(l)],
                ),
              ],
            ),
          ),
          const SizedBox(height: 22),
          ValueListenableBuilder<TextEditingValue>(
            valueListenable: _text,
            builder: (context, value, _) {
              final t = value.text;
              if (t.trim().isEmpty) return _tip();
              final words =
                  t.split(RegExp(r'\s+')).where((w) => w.isNotEmpty).length;
              final lines = t.split('\n').where((l) => l.trim().isNotEmpty).length;
              return FadeSlide(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    const SectionTitle('دەقی دۆزراوە'),
                    Row(
                      children: [
                        _stat('وشە', words),
                        const SizedBox(width: 8),
                        _stat('دێڕ', lines),
                        const SizedBox(width: 8),
                        _stat('پیت', t.length),
                      ],
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: _text,
                      maxLines: null,
                      minLines: 6,
                      textDirection: dirOf(t),
                      style: const TextStyle(fontSize: 15.5, height: 1.55),
                      decoration: const InputDecoration(
                        hintText: 'دەتوانیت دەقەکە دەستکاری بکەیت...',
                      ),
                    ),
                    const SizedBox(height: 12),
                    Row(
                      children: [
                        Expanded(
                          child: SoftButton(
                            icon: Icons.copy_rounded,
                            label: 'کۆپی',
                            onPressed: () => copyText(context, _text.text),
                          ),
                        ),
                        const SizedBox(width: 8),
                        Expanded(
                          child: SoftButton(
                            icon: Icons.share_rounded,
                            label: 'ناردن',
                            onPressed: () => Share.share(_text.text),
                          ),
                        ),
                        const SizedBox(width: 8),
                        Expanded(
                          child: SoftButton(
                            icon: Icons.qr_code_2_rounded,
                            label: 'QR',
                            onPressed: () => Navigator.of(context).push(
                                fadeRoute(GenerateScreen(initialText: _text.text))),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 8),
                    SoftButton(
                      icon: Icons.travel_explore_rounded,
                      label: 'گەڕان لە ئینتەرنێت',
                      onPressed: () => openUri(
                        context,
                        Uri.https('www.google.com', '/search', {
                          'q': _text.text.length > 300
                              ? _text.text.substring(0, 300)
                              : _text.text
                        }),
                      ),
                    ),
                  ],
                ),
              );
            },
          ),
        ],
      ),
    );
  }

  Widget _preview() {
    return ClipRRect(
      borderRadius: BorderRadius.circular(24),
      child: AspectRatio(
        aspectRatio: 4 / 3,
        child: Stack(
          fit: StackFit.expand,
          children: [
            if (_imagePath != null)
              Image.file(File(_imagePath!), fit: BoxFit.cover)
            else
              GlassCard(
                radius: 24,
                onTap: () => _pick(ImageSource.gallery),
                child: const Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    IconBadge(
                        icon: Icons.add_photo_alternate_rounded,
                        gradient: AppColors.warmGradient,
                        size: 64),
                    SizedBox(height: 14),
                    Text('وێنەیەک هەڵبژێرە',
                        style: TextStyle(fontSize: 17, fontWeight: FontWeight.w700)),
                    SizedBox(height: 4),
                    Text('نووسینەکەی بە شێوەی خۆکار دەردەهێنرێت',
                        style: TextStyle(color: AppColors.muted, fontSize: 13)),
                  ],
                ),
              ),
            if (_busy)
              Container(
                color: Colors.black.withOpacity(0.55),
                child: const Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    CircularProgressIndicator(color: AppColors.cyan),
                    SizedBox(height: 14),
                    Text('خەریکی خوێندنەوەی دەقە...',
                        style: TextStyle(fontWeight: FontWeight.w600)),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _langChip(_OcrLang l) {
    final selected = _lang == l.id;
    return GestureDetector(
      onTap: _busy
          ? null
          : () {
              if (_lang == l.id) return;
              setState(() => _lang = l.id);
              if (_lastPaths.isNotEmpty) _process(_lastPaths);
            },
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 200),
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 9),
        decoration: BoxDecoration(
          gradient: selected ? AppColors.warmGradient : null,
          color: selected ? null : Colors.white.withOpacity(0.07),
          borderRadius: BorderRadius.circular(12),
          border: Border.all(color: Colors.white.withOpacity(0.08)),
        ),
        child: Text(l.label, style: const TextStyle(fontWeight: FontWeight.w700)),
      ),
    );
  }

  Widget _stat(String label, int value) {
    return Expanded(
      child: GlassCard(
        padding: const EdgeInsets.symmetric(vertical: 10),
        radius: 16,
        child: Column(
          children: [
            GradientText('$value',
                style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w900)),
            Text(label,
                style: const TextStyle(color: AppColors.muted, fontSize: 12)),
          ],
        ),
      ),
    );
  }

  Widget _tip() {
    return const GlassCard(
      child: Row(
        children: [
          Icon(Icons.lightbulb_rounded, color: AppColors.amber),
          SizedBox(width: 12),
          Expanded(
            child: Text(
              'کوردی سۆرانی، عەرەبی و ئینگلیزی دەناسێتەوە، بێ ئینتەرنێت. بۆ ئەنجامی باشتر وێنەکە ڕوون و ڕاست بگرە و ڕووناکی باش بێت.',
              style: TextStyle(color: AppColors.muted, height: 1.5, fontSize: 13),
            ),
          ),
        ],
      ),
    );
  }
}
