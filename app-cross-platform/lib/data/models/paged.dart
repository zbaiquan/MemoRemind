/// 通用分页结果
class Paged<T> {
  const Paged({
    required this.items,
    required this.total,
    required this.page,
    required this.pageSize,
  });

  final List<T> items;
  final int total;
  final int page;
  final int pageSize;

  bool get hasMore => page * pageSize < total;

  static Paged<T> empty<T>(int pageSize) =>
      Paged<T>(items: const [], total: 0, page: 1, pageSize: pageSize);
}
