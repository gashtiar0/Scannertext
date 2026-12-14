import 'package:flutter/material.dart';
import 'package:share_plus/share_plus.dart';

import '../screens/generate_screen.dart';
import '../services/content.dart';
import '../theme.dart';
import 'common.dart';

Future<void> showResultSheet(BuildContext context, String content,
    {String? format}) {
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (_) => ResultSheet(content: content, format: format),
  );
}

class ResultSheet extends StatelessWidget {
  final String content;
  final String? format;
  const ResultSheet({super.key, required this.content, this.format});

  @override
  Widget build(BuildContext context) {
    final info = detectContent(content);
    final wifi = info.kind == ContentKind.wifi ? parseWifi(content) : null;
    final bottom = MediaQuery.of(context).viewPadding.bottom;

    return Container(
      margin: const EdgeInsets.all(12),
      padding: EdgeInsets.fromLTRB(20, 10, 20, 20 + bottom),
      decoration: BoxDecoration(
        color: AppColors.surface,
        borderRadius: BorderRadius.circular(28),
        border: Border.all(color: Colors.white.withOpacity(0.08)),
        boxShadow: [
          BoxShadow(color: AppColors.violet.withOpacity(0.25), blurRadius: 40),
        ],
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Center(
            child: Container(
              width: 42,
              height: 5,
              decoration: BoxDecoration(
                color: Colors.white24,
                borderRadius: BorderRadius.circular(4),
              ),
            ),
          ),
          const SizedBox(height: 16),
          Row(
            children: [
              IconBadge(icon: info.icon),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(info.label,
                        style: const TextStyle(
                            fontSize: 18, fontWeight: FontWeight.w800)),
                    if (format != null)
                      Text(format!.toUpperCase(),
                          style: const TextStyle(
                              color: AppColors.muted, fontSize: 12.5)),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: 16),
          if (wifi != null) ...[
            _infoRow(context, 'ناوی تۆڕ', wifi['S'] ?? '-'),
            const SizedBox(height: 8),
            _infoRow(context, 'وشەی نهێنی', wifi['P'] ?? '-', copy: true),
            const SizedBox(height: 8),
            _infoRow(context, 'جۆری پاراستن', wifi['T'] ?? '-'),
          ] else
            ConstrainedBox(
              constraints: const BoxConstraints(maxHeight: 240),
              child: Container(
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(
                  color: Colors.white.withOpacity(0.05),
                  borderRadius: BorderRadius.circular(16),
                ),
                child: SingleChildScrollView(
                  child: SelectableText(
                    content,
                    textDirection: dirOf(content),
                    style: const TextStyle(fontSize: 16, height: 1.5),
                  ),
                ),
              ),
            ),
          const SizedBox(height: 16),
          Row(
            children: [
              Expanded(
                child: SoftButton(
                  icon: Icons.copy_rounded,
                  label: 'کۆپی',
                  onPressed: () => copyText(context,
                      wifi != null ? (wifi['P'] ?? content) : content),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: SoftButton(
                  icon: Icons.share_rounded,
                  label: 'ناردن',
                  onPressed: () => Share.share(content),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: SoftButton(
                  icon: Icons.qr_code_2_rounded,
                  label: 'QR',
                  onPressed: () {
                    final nav = Navigator.of(context);
                    nav.pop();
                    nav.push(fadeRoute(GenerateScreen(initialText: content)));
                  },
                ),
              ),
            ],
          ),
          if (info.uri != null) ...[
            const SizedBox(height: 10),
            GradientButton(
              label: info.actionLabel,
              icon: Icons.open_in_new_rounded,
              onPressed: () => openUri(context, info.uri!),
            ),
          ],
        ],
      ),
    );
  }

  Widget _infoRow(BuildContext context, String label, String value,
      {bool copy = false}) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
      decoration: BoxDecoration(
        color: Colors.white.withOpacity(0.05),
        borderRadius: BorderRadius.circular(14),
      ),
      child: Row(
        children: [
          Text(label, style: const TextStyle(color: AppColors.muted)),
          const SizedBox(width: 12),
          Expanded(
            child: SelectableText(value,
                textAlign: TextAlign.end,
                style: const TextStyle(fontWeight: FontWeight.w700)),
          ),
          if (copy)
            IconButton(
              visualDensity: VisualDensity.compact,
              icon: const Icon(Icons.copy_rounded, size: 18),
              onPressed: () => copyText(context, value),
            ),
        ],
      ),
    );
  }
}
