import { Alert, Col, DatePicker, Form, Input, Modal, Row } from 'antd';
import dayjs from 'dayjs';
import { useState } from 'react';
import UploadField from './UploadField';
import FileLink from './FileLink';
import { api, multipart, showError } from '../api/client';
import type { Supplier } from '../api/types';
import { ui } from '../utils/globals';
import { fmtDate, toIso } from '../utils/format';

/** Gia hạn hợp đồng: lập hợp đồng mới, hợp đồng hiện tại được lưu vào lịch sử. */
export default function ContractRenewModal({ supplier, onClose, onSaved }: {
  supplier: Supplier | null; onClose: () => void; onSaved: (s: Supplier) => void;
}) {
  const [form] = Form.useForm();
  const [file, setFile] = useState<File | null>(null);
  const [saving, setSaving] = useState(false);
  const s = supplier;
  // Mặc định: hợp đồng mới nối tiếp ngày hết hạn cũ (hoặc từ hôm nay nếu đã hết hạn), thời hạn 1 năm
  const end = s?.contractEnd ? dayjs(s.contractEnd) : null;
  const start = end && end.isAfter(dayjs(), 'day') ? end.add(1, 'day') : dayjs();
  const minStart = s?.contractStart ? dayjs(s.contractStart) : null;

  const save = async () => {
    const v = await form.validateFields().catch(() => null);
    if (!v || !s) return;
    setSaving(true);
    try {
      const body = { contractNo: v.contractNo, contractStart: toIso(v.period[0]), contractEnd: toIso(v.period[1]), contractNote: v.contractNote };
      const { data } = await api.post<Supplier>(`/suppliers/${s.id}/contract-renewal`, multipart(body, { contractFile: file }));
      ui.message.success(`Đã lập hợp đồng ${data.contractNo} cho ${data.name}`);
      setFile(null);
      onSaved(data);
    } catch (e) { showError(e); } finally { setSaving(false); }
  };

  return (
    <Modal open={!!s} title={`Gia hạn hợp đồng – ${s?.name ?? ''}`} onOk={save} onCancel={() => { setFile(null); onClose(); }}
      okText="Lập hợp đồng mới" cancelText="Hủy" confirmLoading={saving} width={680} destroyOnHidden>
      {s && (
        <>
          {s.contractNo ? (
            <Alert type={s.contractStatus === 'EXPIRED' ? 'error' : s.contractStatus === 'EXPIRING' ? 'warning' : 'info'} showIcon style={{ marginBottom: 16 }}
              message={<>Hợp đồng hiện tại <b>{s.contractNo}</b> ({fmtDate(s.contractStart)} → {fmtDate(s.contractEnd)})
                {s.contractStatus === 'EXPIRED' ? ' đã hết hạn' : s.contractStatus === 'EXPIRING' ? ' sắp hết hạn' : ''}</>}
              description={<>Sau khi lập hợp đồng mới, hợp đồng hiện tại{s.contractFile && <> (tệp <FileLink file={s.contractFile} />)</>} được
                chuyển vào <b>lịch sử hợp đồng</b> và vẫn tra cứu được.</>} />
          ) : (
            <Alert type="info" showIcon style={{ marginBottom: 16 }} message="Nhà cung cấp chưa có hợp đồng – lập hợp đồng đầu tiên." />
          )}
          <Form form={form} layout="vertical" preserve={false}
            initialValues={{ period: [start, start.add(1, 'year').subtract(1, 'day')], contractNote: s.contractNote }}>
            <Row gutter={12}>
              <Col xs={24} sm={10}>
                <Form.Item name="contractNo" label="Số hợp đồng mới" rules={[{ required: true, message: 'Nhập số hợp đồng mới' },
                  { validator: (_, v) => (v && s.contractNo && v.trim().toLowerCase() === s.contractNo.toLowerCase()
                    ? Promise.reject(new Error('Số hợp đồng mới phải khác hợp đồng hiện tại')) : Promise.resolve()) }]}>
                  <Input placeholder="vd: HĐ-2027/HC-04" />
                </Form.Item>
              </Col>
              <Col xs={24} sm={14}>
                <Form.Item name="period" label="Thời hạn hợp đồng mới" rules={[{ required: true, message: 'Chọn thời hạn hợp đồng' }]}
                  extra={minStart ? `Bắt đầu từ ${fmtDate(s.contractStart)} trở về sau` : undefined}>
                  <DatePicker.RangePicker format="DD/MM/YYYY" style={{ width: '100%' }} placeholder={['Từ ngày', 'Đến ngày']}
                    disabledDate={(d) => !!minStart && d.isBefore(minStart, 'day')}
                    presets={[
                      { label: '6 tháng', value: [start, start.add(6, 'month').subtract(1, 'day')] },
                      { label: '1 năm', value: [start, start.add(1, 'year').subtract(1, 'day')] },
                      { label: '2 năm', value: [start, start.add(2, 'year').subtract(1, 'day')] },
                    ]} />
                </Form.Item>
              </Col>
              <Col span={24}>
                <Form.Item name="contractNote" label="Điều khoản / ghi chú" extra="Đã điền sẵn điều khoản của hợp đồng hiện tại – sửa nếu có thay đổi">
                  <Input.TextArea rows={3} />
                </Form.Item>
              </Col>
              <Col span={24}>
                <Form.Item label="Tệp hợp đồng mới (PDF, ảnh, Word – tối đa 10MB)">
                  <UploadField value={file} onChange={setFile} accept=".pdf,.jpg,.jpeg,.png,.webp,.doc,.docx" dragger={false} label="Chọn tệp hợp đồng" />
                </Form.Item>
              </Col>
            </Row>
          </Form>
        </>
      )}
    </Modal>
  );
}
