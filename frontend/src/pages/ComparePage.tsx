import { Alert, Button, Card, Col, DatePicker, Empty, Row, Segmented, Select, Skeleton, Table, Tabs, Tag, Tooltip } from 'antd';
import { FileExcelOutlined, FilePdfOutlined, TrophyOutlined, TeamOutlined, InfoCircleOutlined, SettingOutlined } from '@ant-design/icons';
import dayjs, { type Dayjs } from 'dayjs';
import { useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import PageHeader from '../components/PageHeader';
import StatCard from '../components/StatCard';
import { PairRankChart, RankChart } from '../components/Charts';
import { useFetch } from '../utils/useFetch';
import { download } from '../api/client';
import type { Item, ReportTable } from '../api/types';
import ThresholdModal from '../components/ThresholdModal';
import { StockStatusTag } from '../components/StatusTags';
import { fmtNumber, toIso } from '../utils/format';
import { useAuth } from '../auth/AuthContext';
import { cell } from './ReportsPage';
import ItemFilterBar, { itemFilterParams, type ItemFilterValue } from '../components/ItemFilterBar';

type Row = Record<string, unknown>;
interface Coverage {
  id: string; code: string; name: string; importedDays: number; expectedDays: number; periodDays: number;
  missingDates: string[]; invoiceCount: number;
}
interface RankRow { rank: number; code: string; name: string; unit: string; quantity: number }

const TABS = [
  { key: 'so-sanh-ban-chay', label: 'Mặt hàng bán chạy', icon: <TrophyOutlined /> },
  { key: 'ti-le-khach-mua', label: 'Tỉ lệ khách mua', icon: <TeamOutlined /> },
];

const pct = (v: unknown) => (v === null || v === undefined ? '—' : `${Number(v).toLocaleString('vi-VN', { maximumFractionDigits: 1 })}%`);

/**
 * UC_27, UC_28 – Kế toán: so sánh mặt hàng bán chạy và tỉ lệ khách mua giữa hai cơ sở theo tuần / tháng.
 * Quản lý: cùng giao diện nhưng chỉ có số liệu cơ sở của mình (máy chủ tự giới hạn).
 */
export default function ComparePage() {
  const { branches, user } = useAuth();
  const single = !!user?.branch;
  const [params, setParams] = useSearchParams();
  const type = params.get('loai') ?? 'so-sanh-ban-chay';
  const period = (params.get('ky') ?? 'WEEK') as 'WEEK' | 'MONTH';
  // Mặc định kỳ chứa ngày hôm qua (ngày gần nhất thường đã có doanh số POS)
  const anchor = params.get('ngay') ? dayjs(params.get('ngay')) : dayjs().subtract(1, 'day');
  // Bộ lọc mặt hàng lưu trên địa chỉ trang: loại hàng, nhà cung cấp, danh sách mặt hàng (mh=a,b,c)
  const itemFilter: ItemFilterValue = {
    categoryId: params.get('loaiHang') ?? undefined,
    supplierId: params.get('ncc') ?? undefined,
    itemIds: (params.get('mh') ?? '').split(',').filter(Boolean),
  };
  const setItemFilter = (v: ItemFilterValue) => {
    const next = new URLSearchParams(params);
    const put = (k: string, x?: string) => (x ? next.set(k, x) : next.delete(k));
    put('loaiHang', v.categoryId);
    put('ncc', v.supplierId);
    put('mh', v.itemIds.join(','));
    setParams(next, { replace: true });
  };
  const branchId = params.get('coSo') ?? '';
  const set = (k: string, v?: string) => {
    const next = new URLSearchParams(params);
    if (v) next.set(k, v); else next.delete(k);
    setParams(next, { replace: true });
  };

  const query = {
    period, date: toIso(anchor), ...itemFilterParams(itemFilter),
    // branchId luôn được truyền để không bị thay bằng cơ sở đang xem ở thanh trên
    branchId: type === 'ti-le-khach-mua' && !single ? branchId : '',
  };
  const { data: report, loading } = useFetch<ReportTable>(`/compare/${type}`, query);
  // Quản lý: tồn kho và mốc cảnh báo hiện tại của cơ sở mình để chỉnh ngay trên bảng
  const { data: items, reload: reloadItems } = useFetch<Item[]>(single ? '/items' : null, { active: true });
  const itemByCode = useMemo(() => new Map((items ?? []).map((i) => [i.code, i])), [items]);
  const [editing, setEditing] = useState<{ item: Item; row: Row } | null>(null);

  const ex = (report?.extra ?? {}) as { branches?: Coverage[]; warnings?: string[]; rankings?: Record<string, RankRow[]>; noData?: boolean; period?: { label: string } };
  const cov = ex.branches ?? [];
  const shownBranches = cov.length ? cov : branches.map((b) => ({ ...b, importedDays: 0, expectedDays: 0, periodDays: 0, missingDates: [], invoiceCount: 0 }));
  const ready = report && report.key === type;
  const b1 = shownBranches[0];
  const b2 = shownBranches[1];

  const baseColumns = useMemo(() => (report?.columns ?? []).map((c) => {
    const numeric = ['int', 'money', 'percent'].includes(c.type);
    const isRank = c.key.startsWith('rank_');
    const isDiff = c.key === 'diff' || c.key === 'rateDiff';
    return {
      title: c.title, dataIndex: c.key, key: c.key,
      align: (numeric ? 'right' : 'left') as 'right' | 'left',
      width: c.key === 'name' ? 230 : c.key === 'code' ? 110 : c.key === 'unit' ? 64 : c.type === 'text' ? 120 : isDiff ? 115 : 100,
      fixed: c.key === 'name' ? ('left' as const) : undefined,
      render: (v: unknown) => {
        if (isRank) return v ? <Tag color={Number(v) <= 3 ? 'gold' : 'default'}>#{String(v)}</Tag> : <span className="muted">—</span>;
        if (isDiff && v !== null && v !== undefined) {
          const n = Number(v);
          return <b style={{ color: n > 0 ? '#1f5fae' : n < 0 ? '#c2531f' : undefined }}>{n > 0 ? '+' : ''}{c.type === 'percent' ? pct(n) : fmtNumber(n)}</b>;
        }
        if (c.type === 'percent') return pct(v);
        return cell(c, v);
      },
      sorter: numeric ? (a: Row, b: Row) => Number(a[c.key] ?? -1) - Number(b[c.key] ?? -1) : undefined,
    };
  }), [report]);

  // Quản lý: thêm cột tồn kho, mốc cảnh báo, tồn tối đa và nút sửa mốc bên cạnh từng mặt hàng
  const stockOf = (r: Row) => itemByCode.get(String(r.code));
  const columns = useMemo(() => (!single ? baseColumns : [
    ...baseColumns,
    {
      title: 'Tồn hiện tại', key: 'stock', width: 165, align: 'right' as const,
      render: (_: unknown, r: Row) => {
        const i = stockOf(r);
        return i ? <span style={{ whiteSpace: 'nowrap' }}><b>{fmtNumber(i.currentStock)}</b> <StockStatusTag status={i.stockStatus} stock={i.currentStock} /></span> : <span className="muted">—</span>;
      },
      sorter: (a: Row, b: Row) => (stockOf(a)?.currentStock ?? -1) - (stockOf(b)?.currentStock ?? -1),
    },
    {
      title: <Tooltip title="Mốc tồn thấp / Mức tồn tối đa tại cơ sở">Mốc / Tối đa</Tooltip>, key: 'threshold', width: 120,
      render: (_: unknown, r: Row) => {
        const i = stockOf(r);
        if (!i) return null;
        return <span style={{ whiteSpace: 'nowrap' }}>
          <span style={{ display: 'inline-block', minWidth: 68 }}>{i.minStock} / {i.maxStock ?? '—'}</span>
          <Tooltip title="Sửa mốc cảnh báo và tồn tối đa">
            <Button size="small" icon={<SettingOutlined />} aria-label="Sửa mốc" onClick={() => setEditing({ item: i, row: r })} />
          </Tooltip>
        </span>;
      },
    },
  ]), [baseColumns, single, itemByCode]);

  // Gợi ý trong hộp thoại: lượng bán trong kỳ và trung bình mỗi ngày đã nhập doanh số
  const editInfo = (() => {
    if (!editing || !b1) return undefined;
    const days = b1.importedDays || 0;
    if (type === 'so-sanh-ban-chay') {
      const q = Number(editing.row[`qty_${b1.code}`] ?? 0);
      return <>{ex.period?.label}: bán <b>{fmtNumber(q)} {editing.item.unit.toLowerCase()}</b>
        {days > 0 && <> trong {days} ngày có doanh số, trung bình <b>{(q / days).toLocaleString('vi-VN', { maximumFractionDigits: 1 })}</b>/ngày</>}
        {editing.row[`rank_${b1.code}`] ? <> · hạng #{String(editing.row[`rank_${b1.code}`])}</> : null}. Tồn hiện tại: <b>{fmtNumber(editing.item.currentStock)}</b>.</>;
    }
    return <>{ex.period?.label}: có trong <b>{fmtNumber(Number(editing.row[`inv_${b1.code}`] ?? 0))}</b> hóa đơn, tỉ lệ khách mua <b>{pct(editing.row[`rate_${b1.code}`])}</b>. Tồn hiện tại: <b>{fmtNumber(editing.item.currentStock)}</b>.</>;
  })();

  // Quản lý (một cơ sở): biểu đồ một chuỗi số liệu
  const singleChart = useMemo(() => {
    if (!ready || !single || !b1) return [];
    const key = type === 'so-sanh-ban-chay' ? `qty_${b1.code}` : `rate_${b1.code}`;
    return [...report!.rows]
      .filter((r) => Number(r[key] ?? 0) > 0)
      .sort((x, y) => Number(y[key] ?? 0) - Number(x[key] ?? 0))
      .slice(0, 10)
      .map((r) => ({ name: String(r.name), v: Number(r[key] ?? 0) }));
  }, [ready, single, report, type, b1]);

  const chartData = useMemo(() => {
    if (!ready || !b1 || !b2) return [];
    const rows = [...report!.rows];
    if (type === 'so-sanh-ban-chay') {
      return rows.slice(0, 10).map((r) => ({ name: String(r.name), a: Number(r[`qty_${b1.code}`] ?? 0), b: Number(r[`qty_${b2.code}`] ?? 0) }));
    }
    return rows
      .filter((r) => r[`rate_${b1.code}`] !== undefined && r[`rate_${b2.code}`] !== undefined)
      .sort((x, y) => Math.max(Number(y[`rate_${b1.code}`] ?? 0), Number(y[`rate_${b2.code}`] ?? 0))
        - Math.max(Number(x[`rate_${b1.code}`] ?? 0), Number(x[`rate_${b2.code}`] ?? 0)))
      .slice(0, 10)
      .map((r) => ({ name: String(r.name), a: Number(r[`rate_${b1.code}`] ?? 0), b: Number(r[`rate_${b2.code}`] ?? 0) }));
  }, [ready, report, type, b1, b2]);

  const exportFile = (format: 'xlsx' | 'pdf') => download(`/compare/${type}/export`, { ...query, format });
  const rateBoth = type === 'ti-le-khach-mua' && !branchId;

  return (
    <>
      <PageHeader title={single ? `Bán chạy & tỉ lệ khách mua · ${user!.branch!.name}` : 'So sánh 2 cơ sở'}
        subtitle={single
          ? `Xếp hạng mặt hàng bán chạy và tỉ lệ khách mua của ${user!.branch!.name} theo tuần hoặc tháng, từ doanh số POS đã nhập. Mỗi hóa đơn POS là một lượt khách.`
          : 'Xếp hạng mặt hàng bán chạy và tỉ lệ khách mua của Cơ sở 1 và Cơ sở 2 theo tuần hoặc tháng, từ doanh số POS đã nhập. Mỗi hóa đơn POS là một lượt khách.'}
        extra={<>
          <Button icon={<FileExcelOutlined />} onClick={() => exportFile('xlsx')}>Xuất Excel</Button>
          <Button icon={<FilePdfOutlined />} onClick={() => exportFile('pdf')}>Xuất PDF</Button>
        </>} />

      <Card className="section-card" style={{ marginBottom: 16 }}>
        <Tabs activeKey={type} onChange={(k) => set('loai', k)} style={{ marginTop: -8 }}
          items={TABS.map((t) => ({ key: t.key, label: <span>{t.icon} {t.label}</span> }))} />
        <div className="filter-bar" style={{ marginBottom: 0 }}>
          <Segmented value={period} onChange={(v) => set('ky', String(v))}
            options={[{ label: 'Theo tuần', value: 'WEEK' }, { label: 'Theo tháng', value: 'MONTH' }]} />
          <DatePicker picker={period === 'WEEK' ? 'week' : 'month'} value={anchor} allowClear={false}
            disabledDate={(d) => d.isAfter(dayjs(), 'day')}
            format={(v: Dayjs) => (period === 'WEEK'
              ? `Tuần ${v.startOf('week').format('DD/MM')} – ${v.endOf('week').format('DD/MM/YYYY')}`
              : `Tháng ${v.format('MM/YYYY')}`)}
            onChange={(v) => v && set('ngay', toIso(v))} style={{ minWidth: 230 }} />
          {type === 'ti-le-khach-mua' && !single && (
            <Select value={branchId} onChange={(v) => set('coSo', v || undefined)} style={{ minWidth: 160 }}
              options={[{ value: '', label: 'Cả hai cơ sở' }, ...branches.map((b) => ({ value: b.id, label: b.name }))]} />
          )}
        </div>
        <div className="filter-bar" style={{ marginBottom: 0, marginTop: 12 }}>
          <span className="muted small">Lọc mặt hàng:</span>
          <ItemFilterBar value={itemFilter} onChange={setItemFilter} />
        </div>
      </Card>

      {!ready ? <Skeleton active paragraph={{ rows: 8 }} /> : (
        <>
          <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
            {cov.map((c, i) => (
              <Col xs={24} sm={12} lg={single ? 12 : 6} key={c.id}>
                <StatCard title={`${c.name} · số ngày đã nhập`} tone={c.importedDays < c.expectedDays ? 'warning' : 'info'}
                  value={<><span className={`series-dot s${i + 1}`} />{c.importedDays}/{c.expectedDays} ngày</>}
                  hint={`Kỳ ${c.periodDays} ngày · tính đến hôm qua`} />
              </Col>
            ))}
            {cov.map((c, i) => (
              <Col xs={24} sm={12} lg={single ? 12 : 6} key={`inv-${c.id}`}>
                <StatCard title={`${c.name} · tổng lượt khách`} value={<><span className={`series-dot s${i + 1}`} />{fmtNumber(c.invoiceCount)}</>}
                  hint="số hóa đơn POS trong kỳ" />
              </Col>
            ))}
          </Row>

          {(ex.warnings ?? []).length > 0 && (
            <Alert type="warning" showIcon style={{ marginBottom: 16 }} message={single ? 'Kỳ chưa đủ dữ liệu – số liệu chỉ tính trên các ngày đã nhập doanh số POS' : 'Kỳ chưa đủ dữ liệu – so sánh cần cân nhắc số ngày đã nhập của mỗi cơ sở'}
              description={<ul style={{ margin: 0, paddingLeft: 18 }}>{ex.warnings!.map((w) => <li key={w}>{w}</li>)}</ul>} />
          )}

          {ex.noData ? (
            <Card className="section-card"><Empty description={`Chưa có doanh số POS của cơ sở nào trong ${ex.period?.label ?? 'kỳ đã chọn'}`} /></Card>
          ) : (
            <>
              {single && b1 && (
                <Card className="section-card" style={{ marginBottom: 16 }}
                  title={type === 'so-sanh-ban-chay' ? 'Top 10 mặt hàng bán chạy – số lượng bán' : 'Top 10 mặt hàng có tỉ lệ khách mua cao nhất (%)'}
                  extra={<span className="muted small">{ex.period?.label}</span>}>
                  <RankChart data={singleChart} labelKey="name" valueKey="v"
                    valueLabel={type === 'so-sanh-ban-chay' ? 'SL bán' : 'Tỉ lệ khách mua'}
                    format={type === 'so-sanh-ban-chay' ? undefined : (v) => `${v.toLocaleString('vi-VN', { maximumFractionDigits: 1 })}%`} />
                </Card>
              )}

              {!single && (type === 'so-sanh-ban-chay' || rateBoth) && b1 && b2 && (
                <Card className="section-card" style={{ marginBottom: 16 }}
                  title={type === 'so-sanh-ban-chay' ? 'Top 10 mặt hàng bán chạy (tổng hai cơ sở) – số lượng bán' : 'Top 10 mặt hàng có tỉ lệ khách mua cao nhất (%)'}
                  extra={<span className="muted small">{ex.period?.label}</span>}>
                  <PairRankChart data={chartData} labelKey="name"
                    series={[{ key: 'a', label: b1.name }, { key: 'b', label: b2.name }]}
                    format={type === 'so-sanh-ban-chay' ? undefined : (v) => `${v.toLocaleString('vi-VN', { maximumFractionDigits: 1 })}%`} />
                </Card>
              )}

              {type === 'so-sanh-ban-chay' && !single && (
                <Row gutter={[16, 16]} style={{ marginBottom: 16 }}>
                  {cov.map((c, i) => (
                    <Col xs={24} lg={12} key={c.id}>
                      <Card className="section-card" title={<><span className={`series-dot s${i + 1}`} />Bảng xếp hạng {c.name}</>}
                        extra={<span className="muted small">{c.importedDays} ngày dữ liệu</span>}>
                        <Table<RankRow> size="small" rowKey="code" dataSource={ex.rankings?.[c.code] ?? []}
                          pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
                          locale={{ emptyText: 'Chưa có doanh số trong kỳ' }}
                          columns={[
                            { title: 'Hạng', dataIndex: 'rank', width: 70, render: (v: number) => <Tag color={v <= 3 ? 'gold' : 'default'}>#{v}</Tag> },
                            { title: 'Mặt hàng', dataIndex: 'name', render: (v, r) => <>{v}<div className="muted small">{r.code}</div></> },
                            { title: 'SL bán', dataIndex: 'quantity', align: 'right', width: 100, render: (v, r) => <><b>{fmtNumber(v)}</b> <span className="muted small">{r.unit}</span></> },
                          ]} />
                      </Card>
                    </Col>
                  ))}
                </Row>
              )}

              <Card className="section-card"
                title={type === 'so-sanh-ban-chay'
                  ? (single ? 'Xếp hạng số lượng bán từng mặt hàng' : 'So sánh số lượng bán từng mặt hàng giữa hai cơ sở')
                  : 'Tỉ lệ khách mua theo mặt hàng'}
                extra={<Tooltip title={type === 'so-sanh-ban-chay'
                  ? (single ? 'Các mặt hàng cùng số lượng bán được xếp đồng hạng.' : 'Các mặt hàng cùng số lượng bán được xếp đồng hạng. Chênh lệch = SL Cơ sở 1 − SL Cơ sở 2.')
                  : 'Tỉ lệ khách mua = số hóa đơn có mặt hàng ÷ tổng số hóa đơn của cơ sở × 100%. Mỗi hóa đơn chỉ đếm một lần dù mua nhiều.'}>
                  <span className="muted small"><InfoCircleOutlined /> {report!.subtitle.split(' · ').slice(1).join(' · ')}</span></Tooltip>}>
                <Table rowKey="code" loading={loading} dataSource={report!.rows} columns={columns} size="small"
                  scroll={{ x: columns.reduce((w, c) => w + (c.width ?? 120), 0) }} pagination={{ pageSize: 50, hideOnSinglePage: true }}
                  summary={() => (Object.keys(report!.totals).length > 0 ? (
                    <Table.Summary fixed>
                      <Table.Summary.Row style={{ background: '#f6f8fb' }}>
                        {report!.columns.map((c, i) => (
                          <Table.Summary.Cell key={c.key} index={i} align={['int', 'money', 'percent'].includes(c.type) ? 'right' : 'left'}>
                            <b>{c.key === 'name' ? String(report!.totals[c.key] ?? '') : c.type === 'percent' ? '' : cell(c, report!.totals[c.key])}</b>
                          </Table.Summary.Cell>
                        ))}
                      </Table.Summary.Row>
                    </Table.Summary>
                  ) : null)} />
              </Card>
            </>
          )}
        </>
      )}
      <ThresholdModal item={editing?.item ?? null} info={editInfo} onClose={() => setEditing(null)} onSaved={reloadItems} />
    </>
  );
}
