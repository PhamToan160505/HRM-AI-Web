import React from 'react';
import { Navigate } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import { isTechDepartment } from '../../pages/tech/techHelpers';

function isSalesDepartment(tenPhong) {
  if (!tenPhong) return false;
  const ascii = String(tenPhong)
    .trim()
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd');
  return ascii === 'kinh doanh' || ascii === 'phong kinh doanh';
}

function getFallbackPath(role, tenPhong) {
  const isSales = isSalesDepartment(tenPhong);
  switch (role) {
    case 'admin':
      return '/admin/dashboard';
    case 'ceo':
      return '/ceo/dashboard';
    case 'giam_doc_phong_ban':
      return isSales ? '/director/sales' : '/director/dashboard';
    case 'truong_phong':
      return isSales ? '/manager/sales' : '/manager/dashboard';
    case 'nhan_vien':
      return isSales ? '/employee/sales' : '/employee/dashboard';
    default:
      return '/login';
  }
}

/**
 * Route guard chuyên biệt cho các màn hình Dự án Công nghệ (/tech-projects, /my-projects).
 * Chỉ cho phép: CEO (giám sát chỉ xem), Admin, hoặc thành viên thuộc Phòng Công nghệ / Kỹ thuật.
 * Chặn tuyệt đối các phòng ban khác (Kinh doanh, Tài chính, Nhân sự...) truy cập trực tiếp bằng URL.
 */
export default function RequireTechDepartment({ children }) {
  const { isAuthenticated, role, tenPhong } = useAuth();

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />;
  }

  if (role === 'ceo' || role === 'admin' || isTechDepartment(tenPhong)) {
    return children;
  }

  return <Navigate to={getFallbackPath(role, tenPhong)} replace />;
}
