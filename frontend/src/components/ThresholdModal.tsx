import { Alert, Col, Form, InputNumber, Modal, Row } from 'antd';
import type { ReactNode } from 'react';
import { api, showError } from '../api/client';
import type { Item } from '../api/types';
import { ui } from '../utils/globals';

/**
 * Hộp thoại sửa mốc cảnh báo (tồn thấp) và mức tồn tối đa của một mặt hàng tại cơ sở của Quản lý.
 * Dùng ở trang Cảnh báo tồn kho và trang Bán chạy & tỉ lệ khách mua.
 */
export default function ThresholdModal({ item, onClose, onSaved, info }: {
  item: Item | null; onClose: () => void; onSaved: () => void; info?: ReactNode;
}) {
  const [form] = Form.useForm();

  const save = async () => {
    const v = await form.validateFields().catch(() => null);
    if (!v) return;
    try {
      await api.patch(`/items/${item!.id}/threshold`, v);
      ui.message.success('Đã cập nhật mốc cảnh báo');
      onClose();
      onSaved();
    } catch (e) { showError(e); }
  };

  return (
    <Modal open={!!item} title={`Mốc cảnh báo – ${item?.name ?? ''}`} onOk={save} onCancel={onClose} okText="Lưu" cancelText="Hủy" destroyOnHidden>
      {info && <Alert type="info" showIcon style={{ marginBottom: 16 }} message={info} />}
      <Form form={form} layout="vertical" preserve={false} key={item?.id}
        initialValues={{ minStock: item?.minStock, maxStock: item?.maxStock }}>
        <Row gutter={12}>
          <Col span={12}><Form.Item name="minStock" label="Mốc tồn thấp" rules={[{ required: true, message: 'Nhập mốc' }, { type: 'number', min: 0, message: 'Không được nhỏ hơn 0' }]}
            extra="Cảnh báo khi tồn ≤ mốc này"><InputNumber min={0} style={{ width: '100%' }} /></Form.Item></Col>
          <Col span={12}><Form.Item name="maxStock" label="Mức tồn tối đa" extra="Để trống nếu không giới hạn"><InputNumber min={0} style={{ width: '100%' }} /></Form.Item></Col>
        </Row>
      </Form>
    </Modal>
  );
}
