import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import 'package:mobile_scanner/mobile_scanner.dart';
import 'package:share_plus/share_plus.dart';

import '../services/content.dart';
import '../services/history_store.dart';
import '../theme.dart';
import '../widgets/common.dart';
import '../widgets/result_sheet.dart';

class ScanScreen extends StatefulWidget {
  const ScanScreen({super.key});

  @override
  State<ScanScreen> createState() => _ScanScreenState();
}

class _ScanScreenState extends State<ScanScreen>
    with SingleTickerProviderStateMixin {
  final MobileScannerController controller = MobileScannerController(
    detectionSpeed: DetectionSpeed.normal,
  );
  late final AnimationController _line = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 1900),
  )..repeat(reverse: true);

  bool _handling = false;
  bool _batch = false;
  final List<String> _batchItems = [];
  double _zoom = 0;
  bool _torch = false;
  String? _flash;

  @override
  void dispose() {
    _line.dispose();
    controller.dispose();
    super.dispose();
  }

  Future<void> _onDetect(BarcodeCapture capture) async {
    if (_handling) return;
    final codes =
        capture.barcodes.where((b) => (b.rawValue ?? '').isNotEmpty).toList();
    if (codes.isEmpty) return;
    final b = codes.first;
    final value = b.rawValue!;
    final format = b.format.name;

    if (_batch) {
      if (_batchItems.contains(value)) return;
      if (AppSettings.instance.vibrate) HapticFeedback.mediumImpact();
      HistoryStore.instance.add(HistoryKind.scan, value, format: format);
      setState(() {
        _batchItems.add(value);
        _flash = value;
      });
      Future.delayed(const Duration(milliseconds: 1400), () {
        if (mounted && _flash == value) setState(() => _flash = null);
      });
      return;
    }

    _handling = true;
    if (AppSettings.instance.vibrate) HapticFeedback.heavyImpact();
    HistoryStore.instance.add(HistoryKind.scan, value, format: format);
    if (AppSettings.instance.autoCopy) {
      await Clipboard.setData(ClipboardData(text: value));
    }
    await controller.stop();
    if (!mounted) return;

    final info = detectContent(value);
    if (AppSettings.instance.autoOpenLinks &&
        info.kind == ContentKind.url &&
        info.uri != null) {
      await openUri(context, info.uri!);
    }
    if (!mounted) return;
    await showResultSheet(context, value, format: format);
    if (!mounted) return;
    _handling = false;
    try {
      await controller.start();
    } catch (_) {}
  }

  Future<void> _pickFromGallery() async {
    try {
      final x = await ImagePicker().pickImage(source: ImageSource.gallery);
      if (x == null) return;
      final capture = await controller.analyzeImage(x.path);
      if (!mounted) return;
      if (capture == null || capture.barcodes.isEmpty) {
        showSnack(context, 'هیچ بارکۆدێک لەم وێنەیەدا نەدۆزرایەوە');
        return;
      }
      final wasBatch = _batch;
      _batch = false;
      await _onDetect(capture);
      _batch = wasBatch;
    } catch (e) {
      if (mounted) showSnack(context, 'هەڵە: $e');
    }
  }

  void _showBatchList() {
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (ctx) => Container(
        margin: const EdgeInsets.all(12),
        padding: const EdgeInsets.all(18),
        constraints: BoxConstraints(
            maxHeight: MediaQuery.of(ctx).size.height * 0.7),
        decoration: BoxDecoration(
          color: AppColors.surface,
          borderRadius: BorderRadius.circular(28),
        ),
        child: SafeArea(
          top: false,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text('سکانی کۆمەڵە (${_batchItems.length})',
                  style: const TextStyle(
                      fontSize: 18, fontWeight: FontWeight.w800)),
              const SizedBox(height: 12),
              Flexible(
                child: ListView.separated(
                  shrinkWrap: true,
                  itemCount: _batchItems.length,
                  separatorBuilder: (_, __) =>
                      const Divider(color: Colors.white10, height: 1),
                  itemBuilder: (_, i) => ListTile(
                    contentPadding: EdgeInsets.zero,
                    leading: CircleAvatar(
                      backgroundColor: AppColors.violet.withOpacity(0.25),
                      child: Text('${i + 1}'),
                    ),
                    title: Text(_batchItems[i],
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        textDirection: dirOf(_batchItems[i])),
                    onTap: () => showResultSheet(ctx, _batchItems[i]),
                  ),
                ),
              ),
              const SizedBox(height: 12),
              Row(
                children: [
                  Expanded(
                    child: SoftButton(
                      icon: Icons.copy_all_rounded,
                      label: 'کۆپی هەمووی',
                      onPressed: () => copyText(ctx, _batchItems.join('\n')),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: SoftButton(
                      icon: Icons.share_rounded,
                      label: 'ناردنی هەمووی',
                      onPressed: () => Share.share(_batchItems.join('\n')),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 10),
              SoftButton(
                icon: Icons.delete_outline_rounded,
                label: 'پاککردنەوەی لیست',
                onPressed: () {
                  setState(() => _batchItems.clear());
                  Navigator.of(ctx).pop();
                },
              ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.black,
      body: LayoutBuilder(builder: (context, c) {
        final size = c.biggest;
        final side = math.min(size.width * 0.72, 300.0);
        final window = Rect.fromCenter(
          center: Offset(size.width / 2, size.height * 0.40),
          width: side,
          height: side,
        );
        return Stack(
          children: [
            Positioned.fill(
              child: MobileScanner(
                controller: controller,
                onDetect: _onDetect,
                errorBuilder: (context, error, child) => _CameraError(
                  denied: error.errorCode ==
                      MobileScannerErrorCode.permissionDenied,
                ),
              ),
            ),
            Positioned.fill(
              child: IgnorePointer(
                child: AnimatedBuilder(
                  animation: _line,
                  builder: (_, __) => CustomPaint(
                    painter: ScannerOverlayPainter(
                      window: window,
                      progress: Curves.easeInOut.transform(_line.value),
                    ),
                  ),
                ),
              ),
            ),
            Positioned(
              top: 0,
              left: 0,
              right: 0,
              child: SafeArea(
                child: Padding(
                  padding: const EdgeInsets.all(12),
                  child: Row(
                    children: [
                      _circleBtn(Icons.arrow_back_rounded,
                          () => Navigator.of(context).maybePop()),
                      const Spacer(),
                      GlassCard(
                        radius: 30,
                        padding: const EdgeInsets.symmetric(
                            horizontal: 18, vertical: 10),
                        tint: Colors.black.withOpacity(0.25),
                        child: Text(_batch ? 'سکانی کۆمەڵە' : 'سکانەر',
                            style: const TextStyle(fontWeight: FontWeight.w700)),
                      ),
                      const Spacer(),
                      _circleBtn(
                        _torch ? Icons.flash_on_rounded : Icons.flash_off_rounded,
                        () async {
                          await controller.toggleTorch();
                          setState(() => _torch = !_torch);
                        },
                        active: _torch,
                      ),
                      const SizedBox(width: 8),
                      _circleBtn(Icons.cameraswitch_rounded,
                          () => controller.switchCamera()),
                    ],
                  ),
                ),
              ),
            ),
            Positioned(
              top: window.bottom + 22,
              left: 24,
              right: 24,
              child: AnimatedSwitcher(
                duration: const Duration(milliseconds: 250),
                child: _flash != null
                    ? Container(
                        key: ValueKey(_flash),
                        padding: const EdgeInsets.symmetric(
                            horizontal: 14, vertical: 8),
                        decoration: BoxDecoration(
                          gradient: AppColors.mainGradient,
                          borderRadius: BorderRadius.circular(20),
                        ),
                        child: Text('✓  $_flash',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            textAlign: TextAlign.center,
                            style: const TextStyle(fontWeight: FontWeight.w700)),
                      )
                    : const Text(
                        'بارکۆد یان QR بخەرە ناو چوارچێوەکە',
                        key: ValueKey('hint'),
                        textAlign: TextAlign.center,
                        style: TextStyle(color: Colors.white70, fontSize: 14),
                      ),
              ),
            ),
            Positioned(
              left: 14,
              right: 14,
              bottom: 0,
              child: SafeArea(
                top: false,
                child: Padding(
                  padding: const EdgeInsets.only(bottom: 12),
                  child: GlassCard(
                    tint: Colors.black.withOpacity(0.35),
                    padding: const EdgeInsets.fromLTRB(12, 6, 12, 12),
                    radius: 26,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Row(
                          children: [
                            const Icon(Icons.zoom_out_rounded,
                                size: 20, color: Colors.white70),
                            Expanded(
                              child: Slider(
                                value: _zoom,
                                onChanged: (v) {
                                  setState(() => _zoom = v);
                                  controller.setZoomScale(v);
                                },
                              ),
                            ),
                            const Icon(Icons.zoom_in_rounded,
                                size: 20, color: Colors.white70),
                          ],
                        ),
                        Row(
                          children: [
                            Expanded(
                              child: SoftButton(
                                icon: Icons.photo_library_rounded,
                                label: 'گەلەری',
                                onPressed: _pickFromGallery,
                              ),
                            ),
                            const SizedBox(width: 8),
                            Expanded(
                              child: SoftButton(
                                icon: Icons.burst_mode_rounded,
                                label: 'کۆمەڵە',
                                active: _batch,
                                onPressed: () =>
                                    setState(() => _batch = !_batch),
                              ),
                            ),
                            if (_batch) ...[
                              const SizedBox(width: 8),
                              Expanded(
                                child: SoftButton(
                                  icon: Icons.list_alt_rounded,
                                  label: '${_batchItems.length}',
                                  onPressed: _batchItems.isEmpty
                                      ? null
                                      : _showBatchList,
                                ),
                              ),
                            ],
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ],
        );
      }),
    );
  }

  Widget _circleBtn(IconData icon, VoidCallback onTap, {bool active = false}) {
    return GlassCard(
      radius: 30,
      padding: const EdgeInsets.all(11),
      tint: active
          ? AppColors.amber.withOpacity(0.35)
          : Colors.black.withOpacity(0.25),
      onTap: onTap,
      child: Icon(icon, color: Colors.white, size: 22),
    );
  }
}

class _CameraError extends StatelessWidget {
  final bool denied;
  const _CameraError({required this.denied});

  @override
  Widget build(BuildContext context) {
    return ColoredBox(
      color: AppColors.bg,
      child: Center(
        child: Padding(
          padding: const EdgeInsets.all(32),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const IconBadge(
                  icon: Icons.no_photography_rounded,
                  gradient: AppColors.warmGradient,
                  size: 64),
              const SizedBox(height: 16),
              Text(
                denied
                    ? 'ڕێگە بە بەکارهێنانی کامێرا بدە لە ڕێکخستنەکانی مۆبایل'
                    : 'کامێرا کار ناکات، دووبارە هەوڵ بدەرەوە',
                textAlign: TextAlign.center,
                style: const TextStyle(fontSize: 16),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class ScannerOverlayPainter extends CustomPainter {
  final Rect window;
  final double progress;
  ScannerOverlayPainter({required this.window, required this.progress});

  @override
  void paint(Canvas canvas, Size size) {
    const r = 28.0;
    final bg = Path()..addRect(Offset.zero & size);
    final hole = Path()
      ..addRRect(RRect.fromRectAndRadius(window, const Radius.circular(r)));
    canvas.drawPath(
      Path.combine(PathOperation.difference, bg, hole),
      Paint()..color = Colors.black.withOpacity(0.55),
    );

    final stroke = Paint()
      ..shader = AppColors.mainGradient.createShader(window)
      ..style = PaintingStyle.stroke
      ..strokeWidth = 5
      ..strokeCap = StrokeCap.round;
    const len = 30.0;
    final l = window.left, t = window.top, rr = window.right, b = window.bottom;
    const rad = Radius.circular(r);

    canvas.drawPath(
        Path()
          ..moveTo(l, t + r + len)
          ..lineTo(l, t + r)
          ..arcToPoint(Offset(l + r, t), radius: rad)
          ..lineTo(l + r + len, t),
        stroke);
    canvas.drawPath(
        Path()
          ..moveTo(rr - r - len, t)
          ..lineTo(rr - r, t)
          ..arcToPoint(Offset(rr, t + r), radius: rad)
          ..lineTo(rr, t + r + len),
        stroke);
    canvas.drawPath(
        Path()
          ..moveTo(rr, b - r - len)
          ..lineTo(rr, b - r)
          ..arcToPoint(Offset(rr - r, b), radius: rad)
          ..lineTo(rr - r - len, b),
        stroke);
    canvas.drawPath(
        Path()
          ..moveTo(l + r + len, b)
          ..lineTo(l + r, b)
          ..arcToPoint(Offset(l, b - r), radius: rad)
          ..lineTo(l, b - r - len),
        stroke);

    final y = t + 18 + (window.height - 36) * progress;
    final glowRect = Rect.fromLTWH(l + 20, y - 40, window.width - 40, 40);
    canvas.drawRect(
      glowRect,
      Paint()
        ..shader = LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [AppColors.cyan.withOpacity(0), AppColors.cyan.withOpacity(0.16)],
        ).createShader(glowRect),
    );
    final lineRect = Rect.fromLTWH(l + 20, y - 1.5, window.width - 40, 3);
    canvas.drawRRect(
      RRect.fromRectAndRadius(lineRect, const Radius.circular(2)),
      Paint()
        ..shader = LinearGradient(colors: [
          AppColors.cyan.withOpacity(0),
          AppColors.cyan,
          AppColors.violet,
          AppColors.violet.withOpacity(0),
        ]).createShader(lineRect),
    );
  }

  @override
  bool shouldRepaint(covariant ScannerOverlayPainter old) =>
      old.progress != progress || old.window != window;
}
