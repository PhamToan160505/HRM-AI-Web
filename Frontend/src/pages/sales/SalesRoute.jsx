import React, { lazy, Suspense } from 'react';
import { Navigate } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import { departmentKind, roleBase } from './salesUtils';
import { isTechDepartment } from '../tech/techHelpers';

const SalesPage = lazy(() => import('./SalesPage'));

function canAccessSalesWorkspace(role, tenPhong) {
  if (role === 'ceo') return true;
  if (role === 'admin') return false;
  const kind = departmentKind(tenPhong);
  if (kind === 'SALES') return true;
  if (kind === 'RECEIVER') {
    if (isTechDepartment(tenPhong)) {
      return role === 'truong_phong' || role === 'giam_doc_phong_ban';
    }
    return true; // Phòng Tài chính - Kế toán (tiếp nhận bàn giao tài chính)
  }
  return false;
}

export function SalesRedirect() {
  const { role, tenPhong } = useAuth();
  if (!canAccessSalesWorkspace(role, tenPhong)) {
    if (isTechDepartment(tenPhong) && role === 'nhan_vien') {
      return <Navigate to="/employee/my-projects" replace />;
    }
    return <Navigate to={`${roleBase(role)}/dashboard`} replace />;
  }
  return <Navigate to={`${roleBase(role)}/sales`} replace />;
}

export default function SalesRoute() {
  const { role, tenPhong } = useAuth();
  if (!canAccessSalesWorkspace(role, tenPhong)) {
    if (isTechDepartment(tenPhong) && role === 'nhan_vien') {
      return <Navigate to="/employee/my-projects" replace />;
    }
    return <Navigate to={`${roleBase(role)}/dashboard`} replace />;
  }
  return <Suspense fallback={<p className="p-6 text-slate-600">Đang tải Kinh doanh…</p>}><SalesPage /></Suspense>;
}
