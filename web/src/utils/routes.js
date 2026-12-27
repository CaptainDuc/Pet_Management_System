export function matchesRoute(pathname, routes) {
  return routes.some(route => pathname === route || pathname.startsWith(`${route}/`));
}

export const isAdminPath = pathname => matchesRoute(pathname, ['/admin']);
