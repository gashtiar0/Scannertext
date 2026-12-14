import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';

import '../services/history_store.dart';

enum ContentKind { url, email, phone, sms, wifi, contact, geo, product, text }

class ContentInfo {
  final ContentKind kind;
  final String label;
  final IconData icon;
  final Uri? uri;
  final String actionLabel;

  const ContentInfo(this.kind, this.label, this.icon, this.uri, this.actionLabel);
}

ContentInfo detectContent(String s) {
  final t = s.trim();
  final lower = t.toLowerCase();
  if (lower.startsWith('http://') || lower.startsWith('https://')) {
    return ContentInfo(ContentKind.url, 'بەستەر', Icons.link_rounded,
        Uri.tryParse(t), 'کردنەوەی بەستەر');
  }
  if (lower.startsWith('www.')) {
    return ContentInfo(ContentKind.url, 'بەستەر', Icons.link_rounded,
        Uri.tryParse('https://$t'), 'کردنەوەی بەستەر');
  }
  if (lower.startsWith('wifi:')) {
    return const ContentInfo(
        ContentKind.wifi, 'تۆڕی Wi‑Fi', Icons.wifi_rounded, null, '');
  }
  if (lower.startsWith('mailto:') || lower.startsWith('matmsg:')) {
    Uri? uri;
    if (lower.startsWith('mailto:')) {
      uri = Uri.tryParse(t);
    } else {
      final m = RegExp(r'TO:([^;]*)', caseSensitive: false).firstMatch(t);
      if (m != null) uri = Uri(scheme: 'mailto', path: m.group(1));
    }
    return ContentInfo(ContentKind.email, 'ئیمەیڵ',
        Icons.alternate_email_rounded, uri, 'ناردنی ئیمەیڵ');
  }
  if (RegExp(r'^[\w.+-]+@[\w-]+\.[\w.-]+$').hasMatch(t)) {
    return ContentInfo(ContentKind.email, 'ئیمەیڵ',
        Icons.alternate_email_rounded, Uri(scheme: 'mailto', path: t), 'ناردنی ئیمەیڵ');
  }
  if (lower.startsWith('tel:')) {
    return ContentInfo(ContentKind.phone, 'ژمارەی تەلەفۆن', Icons.call_rounded,
        Uri.tryParse(t), 'پەیوەندیکردن');
  }
  if (lower.startsWith('smsto:') || lower.startsWith('sms:')) {
    final parts = t.split(':');
    final number = parts.length > 1 ? parts[1] : '';
    final body = parts.length > 2 ? parts.sublist(2).join(':') : '';
    return ContentInfo(
        ContentKind.sms,
        'نامەی SMS',
        Icons.sms_rounded,
        Uri(scheme: 'sms', path: number, queryParameters: body.isEmpty ? null : {'body': body}),
        'ناردنی نامە');
  }
  if (lower.startsWith('begin:vcard') || lower.startsWith('mecard:')) {
    return const ContentInfo(ContentKind.contact, 'کارتی پەیوەندی',
        Icons.contact_page_rounded, null, '');
  }
  if (lower.startsWith('geo:')) {
    return ContentInfo(ContentKind.geo, 'شوێن', Icons.place_rounded,
        Uri.tryParse(t), 'کردنەوە لە نەخشە');
  }
  if (RegExp(r'^\d{8,14}$').hasMatch(t)) {
    return ContentInfo(
        ContentKind.product,
        'بارکۆدی کاڵا',
        Icons.shopping_bag_rounded,
        Uri.parse('https://www.google.com/search?q=$t'),
        'گەڕان بۆ کاڵاکە');
  }
  if (RegExp(r'^\+?[0-9][0-9 \-]{5,}$').hasMatch(t)) {
    return ContentInfo(ContentKind.phone, 'ژمارەی تەلەفۆن', Icons.call_rounded,
        Uri(scheme: 'tel', path: t.replaceAll(' ', '')), 'پەیوەندیکردن');
  }
  return ContentInfo(
      ContentKind.text,
      'دەق',
      Icons.notes_rounded,
      Uri.https('www.google.com', '/search', {'q': t}),
      'گەڕان لە ئینتەرنێت');
}

Map<String, String> parseWifi(String s) {
  final res = <String, String>{};
  if (s.length < 5) return res;
  final body = s.substring(5);
  final reg = RegExp(r'([STPH]):((?:\\.|[^;])*);');
  for (final m in reg.allMatches(body)) {
    res[m.group(1)!] = m.group(2)!.replaceAllMapped(
        RegExp(r'\\(.)'), (x) => x.group(1)!);
  }
  return res;
}

TextDirection dirOf(String s) =>
    RegExp(r'[؀-ۿݐ-ݿ]').hasMatch(s)
        ? TextDirection.rtl
        : TextDirection.ltr;

void showSnack(BuildContext context, String msg) {
  final m = ScaffoldMessenger.maybeOf(context);
  if (m == null) return;
  m
    ..hideCurrentSnackBar()
    ..showSnackBar(SnackBar(content: Text(msg)));
}

Future<void> copyText(BuildContext context, String text) async {
  await Clipboard.setData(ClipboardData(text: text));
  if (AppSettings.instance.vibrate) HapticFeedback.lightImpact();
  if (context.mounted) showSnack(context, 'کۆپی کرا ✓');
}

Future<void> openUri(BuildContext context, Uri uri) async {
  bool ok = false;
  try {
    ok = await launchUrl(uri, mode: LaunchMode.externalApplication);
  } catch (_) {
    ok = false;
  }
  if (!ok && context.mounted) {
    showSnack(context, 'نەتوانرا بکرێتەوە');
  }
}

String formatTime(DateTime t) {
  String two(int n) => n.toString().padLeft(2, '0');
  return '${t.year}/${two(t.month)}/${two(t.day)}  ${two(t.hour)}:${two(t.minute)}';
}
