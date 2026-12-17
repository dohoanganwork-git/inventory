import { Alert, Button, Card, Col, DatePicker, Empty, Row, Segmented, Select, Skeleton, Table, Tabs, Tag, Tooltip } from 'antd';
import { FileExcelOutlined, FilePdfOutlined, TrophyOutlined, TeamOutlined, InfoCircleOutlined } from '@ant-design/icons';
import dayjs, { type Dayjs } from 'dayjs';
import { useMemo } from 'react';
import { useSearchParams } from 'react-router-dom';
import PageHeader from '../components/PageHeader';
import StatCard from '../components/StatCard';
import { PairRankChart } from '../components/Charts';
import { useFetch } from '../utils/useFetch';
import { download } from '../api/client';
import type { ReportTable } from '../api/types';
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

/** UC_27, UC_28 – So sánh mặt hàng bán chạy và tỉ lệ khách mua giữa hai cơ sở theo tuần / tháng. */
export default function ComparePage() {
  const { branches } = useAuth();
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
    branchId: type === 'ti-le-khach-mua' ? branchId : '',
  };
  const { data: report, loading } = useFetch<ReportTable>(`/compare/${type}`, query);

  const ex = (report?.extra ?? {}) as { branches?: Coverage[]; warnings?: string[]; rankings?: Record<string, RankRow[]>; noData?: boolean; period?: { label: string } };
  const cov = ex.branches ?? [];
  const shownBranches = cov.length ? cov : branches.map((b) => ({ ...b, importedDays: 0, expectedDays: 0, periodDays: 0, missingDates: [], invoiceCount: 0 }));
  const ready = report && report.key === type;

  const columns = useMemo(() => (report?.columns ?? []).map((c) => {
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

  const b1 = shownBranches[0];
  const b2 = shownBranches[1];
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
      <PageHeader title="So sánh 2 cơ sở"
        subtitle="Xếp hạng mặt hàng bán chạy và tỉ lệ khách mua của Cơ sở 1 và Cơ sở 2 theo tuần hoặc tháng, từ doanh số POS đã nhập. Mỗi hóa đơn POS là một lượt khách."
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
          {type === 'ti-le-khach-mua' && (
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
              <Col xs={24} sm={12} lg={6} key={c.id}>
                <StatCard title={`${c.name} · số ngày đã nhập`} tone={c.importedDays < c.expectedDays ? 'warning' : 'info'}
                  value={<><span className={`series-dot s${i + 1}`} />{c.importedDays}/{c.expectedDays} ngày</>}
                  hint={`Kỳ ${c.periodDays} ngày · tính đến hôm qua`} />
              </Col>
            ))}
            {cov.map((c, i) => (
              <Col xs={24} sm={12} lg={6} key={`inv-${c.id}`}>
                <StatCard title={`${c.name} · tổng lượt khách`} value={<><span className={`series-dot s${i + 1}`} />{fmtNumber(c.invoiceCount)}</>}
                  hint="số hóa đơn POS trong kỳ" />
              </Col>
            ))}
          </Row>

          {(ex.warnings ?? []).length > 0 && (
            <Alert type="warning" showIcon style={{ marginBottom: 16 }} message="Kỳ chưa đủ dữ liệu – so sánh cần cân nhắc số ngày đã nhập của mỗi cơ sở"
              description={<ul style={{ margin: 0, paddingLeft: 18 }}>{ex.warnings!.map((w) => <li key={w}>{w}</li>)}</ul>} />
          )}

          {ex.noData ? (
            <Card className="section-card"><Empty description={`Chưa có doanh số POS của cơ sở nào trong ${ex.period?.label ?? 'kỳ đã chọn'}`} /></Card>
          ) : (
            <>
              {(type === 'so-sanh-ban-chay' || rateBoth) && b1 && b2 && (
                <Card className="section-card" style={{ marginBottom: 16 }}
                  title={type === 'so-sanh-ban-chay' ? 'Top 10 mặt hàng bán chạy (tổng hai cơ sở) – số lượng bán' : 'Top 10 mặt hàng có tỉ lệ khách mua cao nhất (%)'}
                  extra={<span className="muted small">{ex.period?.label}</span>}>
                  <PairRankChart data={chartData} labelKey="name"
                    series={[{ key: 'a', label: b1.name }, { key: 'b', label: b2.name }]}
                    format={type === 'so-sanh-ban-chay' ? undefined : (v) => `${v.toLocaleString('vi-VN', { maximumFractionDigits: 1 })}%`} />
                </Card>
              )}

              {type === 'so-sanh-ban-chay' && (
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
                title={type === 'so-sanh-ban-chay' ? 'So sánh số lượng bán từng mặt hàng giữa hai cơ sở' : 'Tỉ lệ khách mua theo mặt hàng'}
                extra={<Tooltip title={type === 'so-sanh-ban-chay'
                  ? 'Các mặt hàng cùng số lượng bán được xếp đồng hạng. Chênh lệch = SL Cơ sở 1 − SL Cơ sở 2.'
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
    </>
  );
}
