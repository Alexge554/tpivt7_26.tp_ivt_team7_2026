// Адреса страницы проекта (#/projects/:id/settings) и страницы «Качество правил» (#/quality).
// Как и у отчёта, адрес в hash: работают «Назад» и ссылка в новой вкладке.
const ProjectRoute = {
  // { projectId } | null
  parse(hash = window.location.hash) {
    const match = /^#\/projects\/([^/?#]+)\/settings\/?(?:\?.*)?$/.exec(hash);
    if (!match) return null;
    try {
      return { projectId: decodeURIComponent(match[1]) };
    } catch (e) {
      return { projectId: match[1] };
    }
  },

  href(projectId) {
    return `#/projects/${encodeURIComponent(projectId)}/settings`;
  }
};

const QualityRoute = {
  parse(hash = window.location.hash) {
    return /^#\/quality\/?(?:\?.*)?$/.test(hash) ? {} : null;
  },

  href() {
    return '#/quality';
  }
};
