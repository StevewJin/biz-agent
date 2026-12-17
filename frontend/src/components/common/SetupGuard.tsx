import { useEffect, useState, type ReactNode } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { getSetupStatus } from '../../services/api';

/**
 * 安装 / 升级守卫：应用入口统一检查后端安装状态。
 * 未就绪（首次安装、待升级、数据库不可用等）时跳转到 /setup。
 * 公开分享页（/agent/*）与嵌入页（/embed/*）不受影响。
 */
export default function SetupGuard({ children }: { children: ReactNode }) {
  const location = useLocation();
  const navigate = useNavigate();
  const isSetupRoute = location.pathname === '/setup' || location.pathname.startsWith('/setup/');
  const isPublicRoute = location.pathname.startsWith('/agent/') || location.pathname.startsWith('/embed/');
  const [allowed, setAllowed] = useState(false);

  useEffect(() => {
    if (isSetupRoute || isPublicRoute) {
      setAllowed(true);
      return;
    }
    let cancelled = false;
    setAllowed(false);
    getSetupStatus()
      .then((res) => {
        if (cancelled) return;
        if (res.data.phase !== 'READY') {
          navigate('/setup', { replace: true });
        } else {
          setAllowed(true);
        }
      })
      .catch(() => {
        // 状态接口异常时不阻塞原有页面，让页面展示具体错误
        if (!cancelled) setAllowed(true);
      });
    return () => { cancelled = true; };
  }, [isSetupRoute, isPublicRoute, navigate]);

  if (isSetupRoute || isPublicRoute || allowed) {
    return <>{children}</>;
  }
  return (
    <div className="flex min-h-screen items-center justify-center bg-gray-50 text-sm text-gray-400">
      检查系统状态…
    </div>
  );
}
