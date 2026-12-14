import 'package:flutter/material.dart';

import '../services/history_store.dart';
import '../theme.dart';
import '../widgets/common.dart';
import '../widgets/history_tile.dart';

class HistoryScreen extends StatefulWidget {
  const HistoryScreen({super.key});

  @override
  State<HistoryScreen> createState() => _HistoryScreenState();
}

class _HistoryScreenState extends State<HistoryScreen> {
  String _query = '';
  // null = all, 'fav' = favourites, otherwise a HistoryKind name
  String? _filter;

  List<HistoryItem> _filtered() {
    final q = _query.trim().toLowerCase();
    return HistoryStore.instance.items.where((e) {
      if (_filter == 'fav' && !e.favorite) return false;
      if (_filter != null && _filter != 'fav' && e.kind.name != _filter) {
        return false;
      }
      if (q.isNotEmpty && !e.content.toLowerCase().contains(q)) return false;
      return true;
    }).toList();
  }

  @override
  Widget build(BuildContext context) {
    return PageScaffold(
      title: 'مێژوو',
      body: AnimatedBuilder(
        animation: HistoryStore.instance,
        builder: (context, _) {
          final items = _filtered();
          return Column(
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(20, 8, 20, 0),
                child: TextField(
                  onChanged: (v) => setState(() => _query = v),
                  decoration: const InputDecoration(
                    hintText: 'گەڕان...',
                    prefixIcon: Icon(Icons.search_rounded),
                  ),
                ),
              ),
              SizedBox(
                height: 56,
                child: ListView(
                  scrollDirection: Axis.horizontal,
                  padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 10),
                  children: [
                    _chip(null, 'هەمووی'),
                    _chip('fav', '⭐ دڵخواز'),
                    _chip(HistoryKind.scan.name, 'سکان'),
                    _chip(HistoryKind.ocr.name, 'دەق'),
                    _chip(HistoryKind.generated.name, 'دروستکراو'),
                    _chip(HistoryKind.document.name, 'بەڵگەنامە'),
                  ],
                ),
              ),
              Expanded(
                child: items.isEmpty
                    ? const _Empty()
                    : ListView.builder(
                        padding: const EdgeInsets.fromLTRB(20, 4, 20, 32),
                        itemCount: items.length,
                        itemBuilder: (context, i) {
                          final item = items[i];
                          return Dismissible(
                            key: ValueKey(item.id),
                            direction: DismissDirection.horizontal,
                            background: Container(
                              margin: const EdgeInsets.only(bottom: 10),
                              decoration: BoxDecoration(
                                color: AppColors.pink.withOpacity(0.25),
                                borderRadius: BorderRadius.circular(22),
                              ),
                              alignment: Alignment.center,
                              child: const Icon(Icons.delete_rounded),
                            ),
                            onDismissed: (_) {
                              final index =
                                  HistoryStore.instance.items.indexOf(item);
                              HistoryStore.instance.remove(item.id);
                              ScaffoldMessenger.of(context)
                                ..hideCurrentSnackBar()
                                ..showSnackBar(SnackBar(
                                  content: const Text('سڕایەوە'),
                                  action: SnackBarAction(
                                    label: 'گەڕاندنەوە',
                                    textColor: AppColors.cyan,
                                    onPressed: () => HistoryStore.instance
                                        .insertAt(index, item),
                                  ),
                                ));
                            },
                            child: HistoryTile(item: item),
                          );
                        },
                      ),
              ),
            ],
          );
        },
      ),
    );
  }

  Widget _chip(String? value, String label) {
    final selected = _filter == value;
    return Padding(
      padding: const EdgeInsetsDirectional.only(end: 8),
      child: GestureDetector(
        onTap: () => setState(() => _filter = value),
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 200),
          padding: const EdgeInsets.symmetric(horizontal: 14),
          alignment: Alignment.center,
          decoration: BoxDecoration(
            gradient: selected ? AppColors.mainGradient : null,
            color: selected ? null : Colors.white.withOpacity(0.07),
            borderRadius: BorderRadius.circular(12),
          ),
          child: Text(label, style: const TextStyle(fontWeight: FontWeight.w600)),
        ),
      ),
    );
  }
}

class _Empty extends StatelessWidget {
  const _Empty();

  @override
  Widget build(BuildContext context) {
    return const Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          IconBadge(icon: Icons.inbox_rounded, size: 64),
          SizedBox(height: 14),
          Text('هیچ شتێک نییە', style: TextStyle(fontSize: 17, fontWeight: FontWeight.w700)),
          SizedBox(height: 4),
          Text('سکانەکانت لێرە دەردەکەون', style: TextStyle(color: AppColors.muted)),
        ],
      ),
    );
  }
}
