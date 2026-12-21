/** Absolute on POSIX (`/…`), Windows (`C:\…`, `C:/…`), or UNC (`\\…`). */
export function isAbsolutePath(p: string): boolean {
  return p.startsWith('/') || /^[A-Za-z]:[\\/]/.test(p) || p.startsWith('\\\\');
}

export function abbreviateHomePath(input: string): string {
  // Normalize so backslash (`C:\Users\me\…`) and forward-slash homes share
  // one matcher; the caller's separator style is restored on the way out.
  const normalized = input.replace(/\\/g, '/');
  const match = normalized.match(
    /^(?:\/home\/[^/]+|\/Users\/[^/]+|[A-Za-z]:\/Users\/[^/]+)(\/.*)?$/,
  );
  if (!match) return input;
  const rest = match[1] ?? '';
  if (rest === '' || rest === '/') return '~';
  return input.includes('\\') ? `~${rest.replace(/\//g, '\\')}` : `~${rest}`;
}

/** Last path segment, splitting on both `/` and `\` so Windows paths work; trailing separators are ignored. */
export function pathBasename(p: string): string {
  return (
    p
      .replace(/[\\/]+$/, '')
      .split(/[\\/]/)
      .pop() ?? ''
  );
}

/** `/repo/docs/` + `spec.md` → `/repo/docs/spec.md` */
export function joinFolderPath(folder: string, file: string): string {
  return `${folder.replace(/[\\/]+$/, '')}/${file}`;
}

/** `/notes/design/` or `C:\notes\design` → `design`; the root names itself. */
export function folderName(folder: string): string {
  return (
    folder
      .replace(/[\\/]+$/, '')
      .split(/[\\/]/)
      .pop() || folder
  );
}
