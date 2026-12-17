import { Button, Select } from 'antd';
import { ClearOutlined } from '@ant-design/icons';
import { useMemo } from 'react';
import { useFetch } from '../utils/useFetch';
import type { Category, Item, Supplier } from '../api/types';

export interface ItemFilterValue { categoryId?: string; supplierId?: string; itemIds: string[] }
export const EMPTY_ITEM_FILTER: ItemFilterValue = { itemIds: [] };

/** Tham số gửi API: itemIds ghép bằng dấu phẩy (máy chủ nhận dạng "a,b,c"). */
export function itemFilterParams(v: ItemFilterValue, opts: { items?: boolean; category?: boolean; supplier?: boolean } = {}) {
  const { items = true, category = true, supplier = true } = opts;
  return {
    categoryId: category ? v.categoryId : undefined,
    supplierId: supplier ? v.supplierId : undefined,
    itemIds: items && v.itemIds.length ? v.itemIds.join(',') : undefined,
  };
}

interface Props {
  value: ItemFilterValue;
  onChange: (v: ItemFilterValue) => void;
  /** Ẩn ô loại hàng / mặt hàng (ví dụ báo cáo công nợ chỉ lọc theo nhà cung cấp). */
  showCategory?: boolean;
  showItems?: boolean;
}

/** Bộ lọc báo cáo theo loại hàng, nhà cung cấp và nhiều mặt hàng; danh sách mặt hàng thu hẹp theo hai điều kiện trên. */
export default function ItemFilterBar({ value, onChange, showCategory = true, showItems = true }: Props) {
  const { data: categories } = useFetch<Category[]>('/categories');
  const { data: suppliers } = useFetch<Supplier[]>('/suppliers');
  const { data: items } = useFetch<Item[]>(showItems ? '/items' : null);

  const itemOptions = useMemo(() => (items ?? [])
    .filter((i) => (!value.categoryId || i.category.id === value.categoryId) && (!value.supplierId || i.supplier?.id === value.supplierId))
    .map((i) => ({ value: i.id, label: `${i.code} – ${i.name}`, code: i.code })), [items, value.categoryId, value.supplierId]);

  // Đổi loại hàng / nhà cung cấp: bỏ các mặt hàng đã chọn không còn thuộc điều kiện mới
  const narrow = (next: ItemFilterValue) => {
    const ok = new Set((items ?? []).filter((i) => (!next.categoryId || i.category.id === next.categoryId)
      && (!next.supplierId || i.supplier?.id === next.supplierId)).map((i) => i.id));
    onChange({ ...next, itemIds: next.itemIds.filter((id) => ok.has(id)) });
  };

  const active = (showCategory && value.categoryId) || value.supplierId || (showItems && value.itemIds.length > 0);
  return (
    <>
      {showCategory && (
        <Select allowClear placeholder="Tất cả loại hàng" value={value.categoryId} style={{ minWidth: 170 }} aria-label="Lọc theo loại hàng"
          onChange={(v) => narrow({ ...value, categoryId: v })}
          options={(categories ?? []).map((c) => ({ value: c.id, label: c.name }))} />
      )}
      <Select allowClear showSearch optionFilterProp="label" placeholder="Tất cả nhà cung cấp" value={value.supplierId}
        style={{ minWidth: 210 }} aria-label="Lọc theo nhà cung cấp" popupMatchSelectWidth={false}
        onChange={(v) => narrow({ ...value, supplierId: v })}
        options={(suppliers ?? []).map((s) => ({ value: s.id, label: s.name }))} />
      {showItems && (
        <Select mode="multiple" allowClear showSearch optionFilterProp="label" placeholder="Tất cả mặt hàng" value={value.itemIds}
          style={{ minWidth: 320, maxWidth: 560 }} maxTagCount="responsive" optionLabelProp="code" aria-label="Lọc theo mặt hàng" popupMatchSelectWidth={false}
          onChange={(v) => onChange({ ...value, itemIds: v })} options={itemOptions} />
      )}
      {active && <Button icon={<ClearOutlined />} onClick={() => onChange(EMPTY_ITEM_FILTER)}>Xóa bộ lọc</Button>}
    </>
  );
}
