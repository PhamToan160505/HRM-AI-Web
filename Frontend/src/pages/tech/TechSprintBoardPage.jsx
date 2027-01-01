import React, { useCallback, useEffect, useState } from 'react';
import { useLocation, useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, FolderGit2, Layers, RefreshCw } from 'lucide-react';
import api from '../../services/api';
import { useToast } from '../../components/common/Toast';
import ProjectSprintsBoard from './components/ProjectSprintsBoard';
import MilestoneDodModal from './components/MilestoneDodModal';

/**
 * Trang chuyên biệt hiển thị Bảng Trello (Milestones & Tasks) cho từng Sprint của Dự án Công nghệ.
 * Đường dẫn: /:role/tech-projects/:id/sprints/:sprintId (hoặc /employee/my-projects/:id/sprints/:sprintId).
 */
export default function TechSprintBoardPage() {
  const { id, sprintId } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const toast = useToast();

  const projectDetailPath = location.pathname.replace(/\/sprints\/[^/]+\/?$/, '');

  const [projectData, setProjectData] = useState(null);
  const [loadingProject, setLoadingProject] = useState(true);
  const [refreshKey, setRefreshKey] = useState(0);
  const [refreshing, setRefreshing] = useState(false);
  const [canManageAgile, setCanManageAgile] = useState(false);
  const [activeDodMilestone, setActiveDodMilestone] = useState(null);

  const loadProject = useCallback(
    async (silent = false) => {
      if (!id) return;
      try {
        if (!silent) setLoadingProject(true);
        setRefreshing(true);
        const res = await api.get(`/api/tech/projects/${id}`);
        if (res?.data?.data) {
          setProjectData(res.data.data);
        } else if (!silent) {
          toast?.show('Lỗi', 'Không thể tải thông tin dự án.', 'error');
        }
      } catch {
        if (!silent) {
          toast?.show('Lỗi', 'Không thể tải thông tin dự án.', 'error');
        }
      } finally {
        if (!silent) setLoadingProject(false);
        setRefreshing(false);
      }
    },
    [id, toast]
  );

  useEffect(() => {
    loadProject();
  }, [loadProject]);

  useEffect(() => {
    window.scrollTo({ top: 0, behavior: 'instant' });
  }, [id, sprintId]);

  const handleRefreshAll = () => {
    loadProject(true);
    setRefreshKey((k) => k + 1);
  };

  const activeMembers = (projectData?.members || []).filter((m) => m.isActive !== false);
  const isDodReadOnly = Boolean(
    activeDodMilestone?.sprintStatus &&
      ['CLIENT_ACCEPTED', 'HANDED_OVER_TO_SALES', 'SUBMITTED_TO_CLIENT'].includes(activeDodMilestone.sprintStatus)
  );

  return (
    <div className="space-y-4">
      {/* Topbar & Breadcrumb */}
      <div className="bg-white rounded-2xl border border-slate-200 shadow-xs px-4 py-3 sm:px-5 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3 min-w-0">
          <button
            type="button"
            onClick={() => navigate(projectDetailPath)}
            className="shrink-0 inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-800 text-xs font-bold transition cursor-pointer"
          >
            <ArrowLeft size={14} />
            <span>Quay lại Chi tiết Dự án</span>
          </button>

          <div className="min-w-0">
            <div className="flex items-center gap-1.5 text-[11px] font-semibold text-slate-500">
              <FolderGit2 size={12} className="text-blue-600 shrink-0" />
              <span className="font-mono font-bold text-[#0F2557]">
                {projectData?.projectCode || (loadingProject ? '...' : `#${id}`)}
              </span>
              <span>/</span>
              <span className="inline-flex items-center gap-1 text-slate-700 font-bold">
                <Layers size={11} className="text-[#1E3A8A]" />
                <span>Bảng Trello Sprint</span>
              </span>
            </div>
            <h2 className="text-sm sm:text-base font-extrabold text-slate-900 truncate">
              {projectData?.projectName || projectData?.name || (loadingProject ? 'Đang tải dự án...' : 'Dự án Công nghệ')}
            </h2>
          </div>
        </div>

        <button
          type="button"
          onClick={handleRefreshAll}
          disabled={refreshing}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl border border-slate-200 bg-white hover:bg-slate-50 text-slate-700 text-xs font-bold cursor-pointer disabled:opacity-60"
        >
          <RefreshCw size={13} className={refreshing ? 'animate-spin' : ''} />
          <span>Làm mới</span>
        </button>
      </div>

      {/* Bảng Trello chuyên biệt của Sprint */}
      <ProjectSprintsBoard
        mode="sprint-page"
        projectId={id}
        initialSprintId={sprintId}
        activeMembers={activeMembers}
        refreshKey={refreshKey}
        onOpenDod={(ms, sp) =>
          setActiveDodMilestone(sp ? { ...ms, sprintId: sp.id, sprintStatus: sp.status } : ms)
        }
        onOpenSprint={(sp) => navigate(`${projectDetailPath}/sprints/${sp.id}`, { replace: true })}
        onSprintDeleted={() => navigate(projectDetailPath, { replace: true })}
        onBoardLoaded={(b) => setCanManageAgile(Boolean(b?.canManageAgile))}
        onBoardChanged={() => loadProject(true)}
      />

      {/* Popup Checklist DoD ngay trên trang Trello Sprint */}
      <MilestoneDodModal
        isOpen={Boolean(activeDodMilestone)}
        onClose={() => setActiveDodMilestone(null)}
        projectId={projectData?.id ?? Number(id)}
        milestone={activeDodMilestone}
        canManage={canManageAgile}
        readOnly={isDodReadOnly}
        onDodUpdated={() => {
          loadProject(true);
          setRefreshKey((k) => k + 1);
        }}
      />
    </div>
  );
}
