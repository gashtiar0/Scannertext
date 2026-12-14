import 'dart:io';
import 'dart:ui' as ui;

import 'package:barcode_widget/barcode_widget.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:gal/gal.dart';
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart';

import '../services/content.dart';
import '../services/history_store.dart';
import '../theme.dart';
import '../widgets/common.dart';

enum CodeTemplate { text, url, wifi, contact, email, phone, sms }

class _Fmt {
  final String label;
  final Barcode barcode;
  final bool linear;
  final String? hint;
  const _Fmt(this.label, this.barcode, this.linear, [this.hint]);
}

class _CodeStyle {
  final String label;
  final Gradient gradient;
  const _CodeStyle(this.label, this.gradient);
}

class GenerateScreen extends StatefulWidget {
  final String? initialText;
  const GenerateScreen({super.key, this.initialText});

  @override
  State<GenerateScreen> createState() => _GenerateScreenState();
}

class _GenerateScreenState extends State<GenerateScreen> {
  final _previewKey = GlobalKey();
  final Map<String, TextEditingController> _ctrls = {};

  late final List<_Fmt> _formats = [
    _Fmt('QR', Barcode.qrCode(errorCorrectLevel: BarcodeQRCorrectionLevel.high), false),
    _Fmt('Data Matrix', Barcode.dataMatrix(), false),
    _Fmt('Aztec', Barcode.aztec(), false),
    _Fmt('PDF417', Barcode.pdf417(), true),
    _Fmt('Code 128', Barcode.code128(), true),
    _Fmt('Code 39', Barcode.code39(), true, 'تەنها پیتی گەورەی ئینگلیزی و ژمارە'),
    _Fmt('EAN-13', Barcode.ean13(), true, '12 یان 13 ژمارە'),
    _Fmt('EAN-8', Barcode.ean8(), true, '7 یان 8 ژمارە'),
    _Fmt('UPC-A', Barcode.upcA(), true, '11 یان 12 ژمارە'),
  ];

  static const List<_CodeStyle> _styles = [
    _CodeStyle('کلاسیک', LinearGradient(colors: [Colors.black, Colors.black])),
    _CodeStyle('ئاسمان', LinearGradient(
        colors: [Color(0xFF5B3DF5), Color(0xFF00A99D)],
        begin: Alignment.topLeft, end: Alignment.bottomRight)),
    _CodeStyle('ئاگر', LinearGradient(
        colors: [Color(0xFFE0245E), Color(0xFFF08A00)],
        begin: Alignment.topLeft, end: Alignment.bottomRight)),
    _CodeStyle('دارستان', LinearGradient(
        colors: [Color(0xFF0B7A3E), Color(0xFF0088A8)],
        begin: Alignment.topLeft, end: Alignment.bottomRight)),
    _CodeStyle('شەو', LinearGradient(
        colors: [Color(0xFF1A237E), Color(0xFF6A1B9A)],
        begin: Alignment.topLeft, end: Alignment.bottomRight)),
  ];

  CodeTemplate _template = CodeTemplate.text;
  int _fmtIndex = 0;
  int _styleIndex = 1;
  bool _showText = true;
  String _wifiType = 'WPA';
  bool _wifiHidden = false;

  TextEditingController _make(String key, [String text = '']) {
    final c = TextEditingController(text: text);
    c.addListener(() {
      if (mounted) setState(() {});
    });
    _ctrls[key] = c;
    return c;
  }

  TextEditingController _c(String key) => _ctrls[key] ?? _make(key);

  @override
  void initState() {
    super.initState();
    final init = widget.initialText;
    if (init != null && init.isNotEmpty) {
      final lower = init.toLowerCase();
      if (lower.startsWith('http://') || lower.startsWith('https://')) {
        _template = CodeTemplate.url;
        _make('url', init);
      } else {
        _make('text', init);
      }
    }
  }

  @override
  void dispose() {
    for (final c in _ctrls.values) {
      c.dispose();
    }
    super.dispose();
  }

  String get _data {
    String v(String k) => _c(k).text.trim();
    String esc(String s) =>
        s.replaceAllMapped(RegExp(r'([\\;,:"])'), (m) => '\\${m[1]}');
    switch (_template) {
      case CodeTemplate.text:
        return _c('text').text;
      case CodeTemplate.url:
        final u = v('url');
        if (u.isEmpty) return '';
        return u.contains('://') ? u : 'https://$u';
      case CodeTemplate.wifi:
        if (v('ssid').isEmpty) return '';
        return 'WIFI:T:$_wifiType;S:${esc(v('ssid'))};P:${esc(v('wpass'))};${_wifiHidden ? 'H:true;' : ''};';
      case CodeTemplate.contact:
        if (v('name').isEmpty && v('cphone').isEmpty) return '';
        return 'BEGIN:VCARD\nVERSION:3.0\nN:${v('name')}\nFN:${v('name')}\nORG:${v('org')}\nTEL:${v('cphone')}\nEMAIL:${v('cemail')}\nEND:VCARD';
      case CodeTemplate.email:
        if (v('to').isEmpty) return '';
        return 'MATMSG:TO:${v('to')};SUB:${v('sub')};BODY:${v('body')};;';
      case CodeTemplate.phone:
        return v('tel').isEmpty ? '' : 'tel:${v('tel')}';
      case CodeTemplate.sms:
        return v('smsto').isEmpty ? '' : 'SMSTO:${v('smsto')}:${v('smsbody')}';
    }
  }

  bool _isValid(_Fmt f, String data) {
    if (data.isEmpty) return false;
    try {
      return f.barcode.isValid(data);
    } catch (_) {
      return false;
    }
  }

  Future<File?> _renderPng() async {
    final boundary = _previewKey.currentContext?.findRenderObject()
        as RenderRepaintBoundary?;
    if (boundary == null) return null;
    final image = await boundary.toImage(pixelRatio: 4);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    if (bytes == null) return null;
    final dir = await getTemporaryDirectory();
    final f = File(
        '${dir.path}/scanner_code_${DateTime.now().millisecondsSinceEpoch}.png');
    await f.writeAsBytes(bytes.buffer.asUint8List());
    return f;
  }

  Future<void> _share() async {
    try {
      final f = await _renderPng();
      if (f == null) return;
      HistoryStore.instance.add(HistoryKind.generated, _data,
          format: _formats[_fmtIndex].label);
      await Share.shareXFiles([XFile(f.path)]);
    } catch (e) {
      if (mounted) showSnack(context, 'هەڵە: $e');
    }
  }

  Future<void> _save() async {
    try {
      final f = await _renderPng();
      if (f == null) return;
      if (!await Gal.hasAccess()) {
        await Gal.requestAccess();
      }
      await Gal.putImage(f.path, album: 'Smart Scanner');
      HistoryStore.instance.add(HistoryKind.generated, _data,
          format: _formats[_fmtIndex].label);
      if (mounted) showSnack(context, 'لە گەلەری پاشەکەوت کرا ✓');
    } catch (e) {
      if (mounted) showSnack(context, 'پاشەکەوت نەکرا: $e');
    }
  }

  @override
  Widget build(BuildContext context) {
    final fmt = _formats[_fmtIndex];
    final data = _data;
    final valid = _isValid(fmt, data);

    return PageScaffold(
      title: 'دروستکردنی کۆد',
      body: ListView(
        padding: const EdgeInsets.fromLTRB(20, 8, 20, 32),
        children: [
          FadeSlide(child: _previewCard(fmt, data, valid)),
          const SizedBox(height: 14),
          FadeSlide(
            delay: 60,
            child: Row(
              children: [
                Expanded(
                  child: GradientButton(
                    icon: Icons.download_rounded,
                    label: 'پاشەکەوت',
                    onPressed: valid ? _save : null,
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: GradientButton(
                    icon: Icons.share_rounded,
                    label: 'ناردن',
                    gradient: AppColors.warmGradient,
                    onPressed: valid ? _share : null,
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 22),
          FadeSlide(
            delay: 120,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const SectionTitle('جۆری ناوەڕۆک'),
                SizedBox(
                  height: 44,
                  child: ListView(
                    scrollDirection: Axis.horizontal,
                    children: [
                      _templateChip(CodeTemplate.text, 'دەق', Icons.notes_rounded),
                      _templateChip(CodeTemplate.url, 'بەستەر', Icons.link_rounded),
                      _templateChip(CodeTemplate.wifi, 'Wi‑Fi', Icons.wifi_rounded),
                      _templateChip(CodeTemplate.contact, 'پەیوەندی', Icons.person_rounded),
                      _templateChip(CodeTemplate.email, 'ئیمەیڵ', Icons.email_rounded),
                      _templateChip(CodeTemplate.phone, 'تەلەفۆن', Icons.call_rounded),
                      _templateChip(CodeTemplate.sms, 'SMS', Icons.sms_rounded),
                    ],
                  ),
                ),
                const SizedBox(height: 14),
                ..._fields(),
                const SizedBox(height: 20),
                const SectionTitle('جۆری کۆد'),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    for (var i = 0; i < _formats.length; i++)
                      _pill(
                        _formats[i].label,
                        selected: i == _fmtIndex,
                        onTap: () => setState(() => _fmtIndex = i),
                      ),
                  ],
                ),
                if (fmt.hint != null)
                  Padding(
                    padding: const EdgeInsets.only(top: 10),
                    child: Text('ℹ️  ${fmt.hint}',
                        style: const TextStyle(color: AppColors.muted, fontSize: 13)),
                  ),
                const SizedBox(height: 20),
                const SectionTitle('ڕەنگ و شێواز'),
                SizedBox(
                  height: 86,
                  child: ListView.separated(
                    scrollDirection: Axis.horizontal,
                    itemCount: _styles.length,
                    separatorBuilder: (_, __) => const SizedBox(width: 12),
                    itemBuilder: (_, i) => _styleDot(i),
                  ),
                ),
                if (fmt.linear)
                  SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    value: _showText,
                    activeColor: AppColors.cyan,
                    title: const Text('نیشاندانی نووسین لە ژێر بارکۆد'),
                    onChanged: (v) => setState(() => _showText = v),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _previewCard(_Fmt fmt, String data, bool valid) {
    final style = _styles[_styleIndex];
    Widget inner;
    if (data.isEmpty) {
      inner = const SizedBox(
        width: 220,
        height: 220,
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(Icons.qr_code_2_rounded, size: 90, color: Color(0xFFCCCCDD)),
            SizedBox(height: 8),
            Text('شتێک بنووسە بۆ دروستکردنی کۆد',
                style: TextStyle(color: Color(0xFF888899))),
          ],
        ),
      );
    } else {
      inner = ShaderMask(
        blendMode: BlendMode.srcIn,
        shaderCallback: (r) => style.gradient.createShader(r),
        child: BarcodeWidget(
          barcode: fmt.barcode,
          data: data,
          width: fmt.linear ? 280 : 220,
          height: fmt.linear ? 130 : 220,
          color: Colors.black,
          backgroundColor: Colors.transparent,
          drawText: fmt.linear && _showText,
          style: const TextStyle(
              fontSize: 15, color: Colors.black, fontWeight: FontWeight.w600),
          errorBuilder: (context, error) => SizedBox(
            width: 240,
            height: 140,
            child: Center(
              child: Text(
                'ئەم ناوەڕۆکە بۆ ${fmt.label} گونجاو نییە\n$error',
                textAlign: TextAlign.center,
                style: const TextStyle(color: Colors.black, fontSize: 13),
              ),
            ),
          ),
        ),
      );
    }

    return Container(
      padding: const EdgeInsets.all(6),
      decoration: BoxDecoration(
        gradient: valid ? AppColors.mainGradient : null,
        color: valid ? null : Colors.white.withOpacity(0.08),
        borderRadius: BorderRadius.circular(30),
        boxShadow: valid
            ? [
                BoxShadow(
                    color: AppColors.violet.withOpacity(0.35),
                    blurRadius: 30,
                    offset: const Offset(0, 12))
              ]
            : null,
      ),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(24),
        child: RepaintBoundary(
          key: _previewKey,
          child: Container(
            color: Colors.white,
            padding: const EdgeInsets.all(24),
            alignment: Alignment.center,
            child: inner,
          ),
        ),
      ),
    );
  }

  List<Widget> _fields() {
    Widget f(String key, String label,
        {IconData? icon,
        TextInputType? type,
        int maxLines = 1,
        bool ltr = true,
        bool obscure = false}) {
      return Padding(
        padding: const EdgeInsets.only(bottom: 10),
        child: TextField(
          controller: _c(key),
          keyboardType: type,
          maxLines: maxLines,
          minLines: 1,
          textDirection: ltr ? TextDirection.ltr : null,
          decoration: InputDecoration(
            labelText: label,
            prefixIcon: icon != null ? Icon(icon, size: 20) : null,
          ),
        ),
      );
    }

    switch (_template) {
      case CodeTemplate.text:
        return [f('text', 'دەق یان هەر شتێک', icon: Icons.notes_rounded, maxLines: 5, ltr: false)];
      case CodeTemplate.url:
        return [f('url', 'بەستەر (example.com)', icon: Icons.link_rounded, type: TextInputType.url)];
      case CodeTemplate.wifi:
        return [
          f('ssid', 'ناوی تۆڕ (SSID)', icon: Icons.wifi_rounded),
          f('wpass', 'وشەی نهێنی', icon: Icons.lock_rounded),
          Row(
            children: [
              for (final t in const ['WPA', 'WEP', 'nopass'])
                Padding(
                  padding: const EdgeInsetsDirectional.only(end: 8),
                  child: _pill(t == 'nopass' ? 'بێ پاسوۆرد' : t,
                      selected: _wifiType == t,
                      onTap: () => setState(() => _wifiType = t)),
                ),
            ],
          ),
          SwitchListTile(
            contentPadding: EdgeInsets.zero,
            value: _wifiHidden,
            activeColor: AppColors.cyan,
            title: const Text('تۆڕی شاراوە'),
            onChanged: (v) => setState(() => _wifiHidden = v),
          ),
        ];
      case CodeTemplate.contact:
        return [
          f('name', 'ناو', icon: Icons.person_rounded, ltr: false),
          f('cphone', 'ژمارەی تەلەفۆن', icon: Icons.call_rounded, type: TextInputType.phone),
          f('cemail', 'ئیمەیڵ', icon: Icons.email_rounded, type: TextInputType.emailAddress),
          f('org', 'کۆمپانیا / کار', icon: Icons.business_rounded, ltr: false),
        ];
      case CodeTemplate.email:
        return [
          f('to', 'ئیمەیڵی وەرگر', icon: Icons.email_rounded, type: TextInputType.emailAddress),
          f('sub', 'بابەت', icon: Icons.subject_rounded, ltr: false),
          f('body', 'نامە', icon: Icons.notes_rounded, maxLines: 4, ltr: false),
        ];
      case CodeTemplate.phone:
        return [f('tel', 'ژمارەی تەلەفۆن', icon: Icons.call_rounded, type: TextInputType.phone)];
      case CodeTemplate.sms:
        return [
          f('smsto', 'ژمارەی وەرگر', icon: Icons.call_rounded, type: TextInputType.phone),
          f('smsbody', 'نامە', icon: Icons.sms_rounded, maxLines: 3, ltr: false),
        ];
    }
  }

  Widget _templateChip(CodeTemplate t, String label, IconData icon) {
    final selected = _template == t;
    return Padding(
      padding: const EdgeInsetsDirectional.only(end: 8),
      child: GestureDetector(
        onTap: () => setState(() => _template = t),
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 220),
          padding: const EdgeInsets.symmetric(horizontal: 14),
          decoration: BoxDecoration(
            gradient: selected ? AppColors.mainGradient : null,
            color: selected ? null : Colors.white.withOpacity(0.07),
            borderRadius: BorderRadius.circular(14),
            border: Border.all(color: Colors.white.withOpacity(0.08)),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 18, color: Colors.white),
              const SizedBox(width: 6),
              Text(label, style: const TextStyle(fontWeight: FontWeight.w600)),
            ],
          ),
        ),
      ),
    );
  }

  Widget _pill(String label, {required bool selected, required VoidCallback onTap}) {
    return GestureDetector(
      onTap: onTap,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 200),
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 9),
        decoration: BoxDecoration(
          color: selected
              ? AppColors.cyan.withOpacity(0.18)
              : Colors.white.withOpacity(0.06),
          borderRadius: BorderRadius.circular(12),
          border: Border.all(
            color: selected ? AppColors.cyan : Colors.white.withOpacity(0.08),
          ),
        ),
        child: Text(
          label,
          style: TextStyle(
            fontWeight: FontWeight.w600,
            color: selected ? AppColors.cyan : AppColors.text,
          ),
        ),
      ),
    );
  }

  Widget _styleDot(int i) {
    final s = _styles[i];
    final selected = i == _styleIndex;
    return GestureDetector(
      onTap: () => setState(() => _styleIndex = i),
      child: Column(
        children: [
          AnimatedContainer(
            duration: const Duration(milliseconds: 200),
            width: 54,
            height: 54,
            padding: const EdgeInsets.all(3),
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              border: Border.all(
                color: selected ? AppColors.cyan : Colors.transparent,
                width: 2.5,
              ),
            ),
            child: Container(
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                gradient: s.gradient,
                border: Border.all(color: Colors.white24),
              ),
            ),
          ),
          const SizedBox(height: 6),
          Text(s.label,
              style: TextStyle(
                  fontSize: 12,
                  color: selected ? AppColors.cyan : AppColors.muted)),
        ],
      ),
    );
  }
}
