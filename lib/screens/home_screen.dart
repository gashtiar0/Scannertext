import 'package:flutter/material.dart';

import '../services/history_store.dart';
import '../theme.dart';
import '../widgets/common.dart';
import '../widgets/history_tile.dart';
import 'document_screen.dart';
import 'generate_screen.dart';
import 'history_screen.dart';
import 'ocr_screen.dart';
import 'scan_screen.dart';

class HomeScreen extends StatelessWidget {
  const HomeScreen({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: AuroraBackground(
        child: SafeArea(
          child: AnimatedBuilder(
            animation: HistoryStore.instance,
            builder: (context, _) {
              final recent = HistoryStore.instance.items.take(4).toList();
              return ListView(
                padding: const EdgeInsets.fromLTRB(20, 14, 20, 32),
                children: [
                  FadeSlide(child: _header(context)),
                  const SizedBox(height: 22),
                  FadeSlide(delay: 90, child: _heroCard(context)),
                  const SizedBox(height: 16),
                  FadeSlide(
                    delay: 180,
                    child: GridView.count(
                      crossAxisCount: 2,
                      shrinkWrap: true,
                      physics: const NeverScrollableScrollPhysics(),
                      mainAxisSpacing: 14,
                      crossAxisSpacing: 14,
                      childAspectRatio: 1.08,
                      children: [
                        _tool(
                          context,
                          icon: Icons.text_fields_rounded,
                          title: 'وێنە بۆ دەق',
                          subtitle: 'دەرهێنانی نووسین لە وێنە',
                          gradient: AppColors.warmGradient,
                          page: const OcrScreen(),
                        ),
                        _tool(
                          context,
                          icon: Icons.qr_code_2_rounded,
                          title: 'دروستکردنی کۆد',
                          subtitle: 'QR و ٩ جۆری بارکۆد',
                          gradient: AppColors.blueGradient,
                          page: const GenerateScreen(),
                        ),
                        _tool(
                          context,
                          icon: Icons.document_scanner_rounded,
                          title: 'سکانی بەڵگەنامە',
                          subtitle: 'بڕینی خۆکار و فلتەر',
                          gradient: AppColors.purpleGradient,
                          page: const DocumentScreen(),
                        ),
                        _tool(
                          context,
                          icon: Icons.history_rounded,
                          title: 'مێژوو',
                          subtitle: '${HistoryStore.instance.items.length} تۆمار',
                          gradient: AppColors.mainGradient,
                          page: const HistoryScreen(),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 26),
                  if (recent.isNotEmpty)
                    FadeSlide(
                      delay: 260,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          SectionTitle(
                            'دوایین چالاکییەکان',
                            trailing: TextButton(
                              onPressed: () => Navigator.of(context)
                                  .push(fadeRoute(const HistoryScreen())),
                              child: const Text('هەمووی',
                                  style: TextStyle(color: AppColors.cyan)),
                            ),
                          ),
                          ...recent.map((e) => HistoryTile(item: e)),
                        ],
                      ),
                    ),
                ],
              );
            },
          ),
        ),
      ),
    );
  }

  Widget _header(BuildContext context) {
    return Row(
      children: [
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text('بەخێربێیت 👋',
                  style: TextStyle(color: AppColors.muted, fontSize: 14)),
              const SizedBox(height: 4),
              GradientText(
                'سکانەری زیرەک',
                style: const TextStyle(
                    fontSize: 30, fontWeight: FontWeight.w900, height: 1.2),
              ),
            ],
          ),
        ),
        GlassCard(
          padding: const EdgeInsets.all(12),
          radius: 16,
          onTap: () => _showSettings(context),
          child: const Icon(Icons.tune_rounded, color: AppColors.text),
        ),
      ],
    );
  }

  Widget _heroCard(BuildContext context) {
    return GestureDetector(
      onTap: () => Navigator.of(context).push(fadeRoute(const ScanScreen())),
      child: Container(
        height: 170,
        decoration: BoxDecoration(
          gradient: const LinearGradient(
            colors: [Color(0xFF6A4DFF), Color(0xFF00C2B8)],
            begin: Alignment.topRight,
            end: Alignment.bottomLeft,
          ),
          borderRadius: BorderRadius.circular(28),
          boxShadow: [
            BoxShadow(
              color: AppColors.violet.withOpacity(0.45),
              blurRadius: 30,
              offset: const Offset(0, 14),
            ),
          ],
        ),
        child: Stack(
          children: [
            Positioned(
              left: -30,
              bottom: -40,
              child: Icon(Icons.qr_code_2_rounded,
                  size: 190, color: Colors.white.withOpacity(0.12)),
            ),
            Padding(
              padding: const EdgeInsets.all(22),
              child: Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        Container(
                          padding: const EdgeInsets.symmetric(
                              horizontal: 10, vertical: 4),
                          decoration: BoxDecoration(
                            color: Colors.white.withOpacity(0.2),
                            borderRadius: BorderRadius.circular(20),
                          ),
                          child: const Text('⚡ خێرا و بێ ئینتەرنێت',
                              style: TextStyle(
                                  fontSize: 12, fontWeight: FontWeight.w600)),
                        ),
                        const SizedBox(height: 12),
                        const Text('سکانی QR و بارکۆد',
                            style: TextStyle(
                                fontSize: 22, fontWeight: FontWeight.w900)),
                        const SizedBox(height: 4),
                        Text('کامێرا یان وێنەی گەلەری',
                            style: TextStyle(
                                color: Colors.white.withOpacity(0.85))),
                      ],
                    ),
                  ),
                  const _PulseScanIcon(),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _tool(
    BuildContext context, {
    required IconData icon,
    required String title,
    required String subtitle,
    required Gradient gradient,
    required Widget page,
  }) {
    return GlassCard(
      onTap: () => Navigator.of(context).push(fadeRoute(page)),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          IconBadge(icon: icon, gradient: gradient),
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(title,
                  style: const TextStyle(
                      fontSize: 16, fontWeight: FontWeight.w800)),
              const SizedBox(height: 2),
              Text(subtitle,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(color: AppColors.muted, fontSize: 12)),
            ],
          ),
        ],
      ),
    );
  }

  void _showSettings(BuildContext context) {
    showModalBottomSheet<void>(
      context: context,
      backgroundColor: Colors.transparent,
      builder: (ctx) => AnimatedBuilder(
        animation: AppSettings.instance,
        builder: (ctx, _) {
          final s = AppSettings.instance;
          return Container(
            margin: const EdgeInsets.all(12),
            padding: const EdgeInsets.fromLTRB(8, 16, 8, 16),
            decoration: BoxDecoration(
              color: AppColors.surface,
              borderRadius: BorderRadius.circular(28),
            ),
            child: SafeArea(
              top: false,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Text('ڕێکخستنەکان',
                      style: TextStyle(fontSize: 18, fontWeight: FontWeight.w800)),
                  const SizedBox(height: 8),
                  SwitchListTile(
                    value: s.vibrate,
                    activeColor: AppColors.cyan,
                    title: const Text('لەرزین لە کاتی سکان'),
                    secondary: const Icon(Icons.vibration_rounded),
                    onChanged: (v) => s.set('vibrate', v),
                  ),
                  SwitchListTile(
                    value: s.autoCopy,
                    activeColor: AppColors.cyan,
                    title: const Text('کۆپیکردنی خۆکار'),
                    subtitle: const Text('ئەنجامی سکان خۆکار کۆپی دەبێت',
                        style: TextStyle(color: AppColors.muted, fontSize: 12)),
                    secondary: const Icon(Icons.copy_all_rounded),
                    onChanged: (v) => s.set('autoCopy', v),
                  ),
                  SwitchListTile(
                    value: s.autoOpenLinks,
                    activeColor: AppColors.cyan,
                    title: const Text('کردنەوەی خۆکاری بەستەر'),
                    secondary: const Icon(Icons.link_rounded),
                    onChanged: (v) => s.set('autoOpenLinks', v),
                  ),
                  const Divider(color: Colors.white12),
                  ListTile(
                    leading: const Icon(Icons.delete_sweep_rounded,
                        color: AppColors.pink),
                    title: const Text('سڕینەوەی مێژوو'),
                    subtitle: const Text('دڵخوازەکان دەمێننەوە',
                        style: TextStyle(color: AppColors.muted, fontSize: 12)),
                    onTap: () {
                      HistoryStore.instance.clear();
                      Navigator.of(ctx).pop();
                    },
                  ),
                  const Padding(
                    padding: EdgeInsets.only(top: 6),
                    child: Text('Smart Scanner · v1.0',
                        style: TextStyle(color: AppColors.muted, fontSize: 12)),
                  ),
                ],
              ),
            ),
          );
        },
      ),
    );
  }
}

class _PulseScanIcon extends StatefulWidget {
  const _PulseScanIcon();

  @override
  State<_PulseScanIcon> createState() => _PulseScanIconState();
}

class _PulseScanIconState extends State<_PulseScanIcon>
    with SingleTickerProviderStateMixin {
  late final AnimationController _c = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 1600),
  )..repeat();

  @override
  void dispose() {
    _c.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: 86,
      height: 86,
      child: AnimatedBuilder(
        animation: _c,
        builder: (context, _) {
          final v = _c.value;
          return Stack(
            alignment: Alignment.center,
            children: [
              Container(
                width: 60 + 26 * v,
                height: 60 + 26 * v,
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: Colors.white.withOpacity(0.25 * (1 - v)),
                ),
              ),
              Container(
                width: 62,
                height: 62,
                decoration: const BoxDecoration(
                  shape: BoxShape.circle,
                  color: Colors.white,
                ),
                child: const Icon(Icons.qr_code_scanner_rounded,
                    color: Color(0xFF6A4DFF), size: 32),
              ),
            ],
          );
        },
      ),
    );
  }
}
