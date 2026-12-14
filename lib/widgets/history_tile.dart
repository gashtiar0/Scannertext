import 'package:flutter/material.dart';

import '../services/content.dart';
import '../services/history_store.dart';
import '../theme.dart';
import 'common.dart';
import 'result_sheet.dart';

IconData kindIcon(HistoryKind k) {
  switch (k) {
    case HistoryKind.scan:
      return Icons.qr_code_scanner_rounded;
    case HistoryKind.ocr:
      return Icons.text_fields_rounded;
    case HistoryKind.generated:
      return Icons.qr_code_2_rounded;
    case HistoryKind.document:
      return Icons.description_rounded;
  }
}

Gradient kindGradient(HistoryKind k) {
  switch (k) {
    case HistoryKind.scan:
      return AppColors.mainGradient;
    case HistoryKind.ocr:
      return AppColors.warmGradient;
    case HistoryKind.generated:
      return AppColors.blueGradient;
    case HistoryKind.document:
      return AppColors.purpleGradient;
  }
}

String kindLabel(HistoryKind k) {
  switch (k) {
    case HistoryKind.scan:
      return 'سکان';
    case HistoryKind.ocr:
      return 'دەق';
    case HistoryKind.generated:
      return 'دروستکراو';
    case HistoryKind.document:
      return 'بەڵگەنامە';
  }
}

class HistoryTile extends StatelessWidget {
  final HistoryItem item;
  const HistoryTile({super.key, required this.item});

  @override
  Widget build(BuildContext context) {
    final preview = item.content.replaceAll('\n', ' ');
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: GlassCard(
        padding: const EdgeInsets.fromLTRB(12, 12, 6, 12),
        onTap: () => showResultSheet(context, item.content, format: item.format),
        child: Row(
          children: [
            IconBadge(icon: kindIcon(item.kind), gradient: kindGradient(item.kind), size: 42),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    preview,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    textDirection: dirOf(preview),
                    style: const TextStyle(fontWeight: FontWeight.w600, height: 1.35),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    '${kindLabel(item.kind)}${item.format != null ? ' · ${item.format!.toUpperCase()}' : ''}  ·  ${formatTime(item.time)}',
                    style: const TextStyle(color: AppColors.muted, fontSize: 12),
                  ),
                ],
              ),
            ),
            IconButton(
              icon: Icon(
                item.favorite ? Icons.star_rounded : Icons.star_outline_rounded,
                color: item.favorite ? AppColors.amber : AppColors.muted,
              ),
              onPressed: () => HistoryStore.instance.toggleFavorite(item.id),
            ),
          ],
        ),
      ),
    );
  }
}
