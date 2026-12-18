import {
  AUDIO_FILE_REGEX,
  base64Encode,
  type RemoteBrowserEntry,
  type RemoteServerProfile,
} from './types';

export function webdavAuthHeaders(server: RemoteServerProfile): Record<string, string> {
  if (!server.username) return {};
  const token = base64Encode(`${server.username}:${server.password ?? ''}`);
  return { Authorization: `Basic ${token}` };
}

function joinWebdavUrl(baseUrl: string, subPath: string): string {
  const cleanBase = baseUrl.trim().replace(/\/+$/, '');
  const cleanSub = subPath.trim().replace(/^\/+/, '');
  if (!cleanSub) return `${cleanBase}/`;
  const encoded = cleanSub
    .split('/')
    .map((seg) => encodeURIComponent(decodeURIComponent(seg)))
    .join('/');
  return `${cleanBase}/${encoded}`;
}

export async function listWebdavDirectory(
  server: RemoteServerProfile,
  subPath = '',
): Promise<RemoteBrowserEntry[]> {
  const url = joinWebdavUrl(server.hostOrUrl, subPath);
  const authHeaders = webdavAuthHeaders(server);
  const res = await fetch(url, {
    method: 'PROPFIND',
    headers: {
      ...authHeaders,
      Depth: '1',
      'Content-Type': 'application/xml; charset=utf-8',
    },
    body: '<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getcontenttype/></d:prop></d:propfind>',
  });
  if (!res.ok && res.status !== 207) {
    throw new Error(`WebDAV PROPFIND failed (HTTP ${res.status})`);
  }
  const xml = await res.text();
  return parsePropfindXml(server, url, xml, authHeaders);
}

const COVER_IMAGE_REGEX = /^(cover|folder|front|album|artwork)\.(jpe?g|png|webp)$/i;

function parsePropfindXml(
  server: RemoteServerProfile,
  requestUrl: string,
  xml: string,
  authHeaders: Record<string, string>,
): RemoteBrowserEntry[] {
  const parsedReq = new URL(requestUrl);
  const basePathNorm = parsedReq.pathname.replace(/\/+$/, '');
  const rootBase = new URL(server.hostOrUrl.trim().replace(/\/+$/, '') + '/');
  const rootPathNorm = rootBase.pathname.replace(/\/+$/, '');

  const responseRegex = /<(?:\w+:)?response\b[^>]*>([\s\S]*?)<\/(?:\w+:)?response>/gi;
  const entries: RemoteBrowserEntry[] = [];
  let folderCoverUrl: string | undefined;
  let match: RegExpExecArray | null;

  while ((match = responseRegex.exec(xml)) !== null) {
    const block = match[1];
    const hrefMatch = /<(?:\w+:)?href\b[^>]*>([^<]+)<\/(?:\w+:)?href>/i.exec(block);
    if (!hrefMatch) continue;

    const rawHref = hrefMatch[1].trim();
    let itemUrl: URL;
    try {
      itemUrl = new URL(rawHref, parsedReq.origin);
    } catch {
      continue;
    }

    const itemPathNorm = itemUrl.pathname.replace(/\/+$/, '');
    if (itemPathNorm === basePathNorm) continue; // skip self

    const isCollection =
      /<(?:\w+:)?collection\b[^>]*\/?>/i.test(block) || rawHref.endsWith('/');
    const decodedSegment = decodeURIComponent(itemPathNorm.split('/').pop() || '');
    if (!decodedSegment) continue;

    if (!isCollection && !folderCoverUrl && COVER_IMAGE_REGEX.test(decodedSegment)) {
      folderCoverUrl = itemUrl.toString();
      continue;
    }

    if (!isCollection && !AUDIO_FILE_REGEX.test(decodedSegment)) continue;

    const sizeMatch = /<(?:\w+:)?getcontentlength\b[^>]*>(\d+)<\/(?:\w+:)?getcontentlength>/i.exec(block);
    const size = sizeMatch ? Number(sizeMatch[1]) : undefined;

    const relPath = itemPathNorm.startsWith(rootPathNorm)
      ? itemPathNorm.slice(rootPathNorm.length).replace(/^\/+/, '')
      : itemPathNorm.replace(/^\/+/, '');
    const decodedRelPath = relPath
      .split('/')
      .map((s) => decodeURIComponent(s))
      .join('/');

    entries.push({
      id: `webdav:${server.id}:${itemUrl.toString()}`,
      name: decodedSegment,
      path: decodedRelPath,
      isDirectory: isCollection,
      size,
      track: isCollection
        ? undefined
        : {
            id: `webdav:${server.id}:${itemUrl.toString()}`,
            title: decodedSegment.replace(/\.[^.]+$/, ''),
            artist: server.name,
            album: decodedRelPath.split('/').slice(0, -1).pop() || 'WebDAV',
            uri: itemUrl.toString(),
            headers: authHeaders,
            source: 'webdav',
          },
    });
  }

  if (folderCoverUrl) {
    for (const entry of entries) {
      if (entry.track && !entry.track.artworkUrl) {
        entry.track.artworkUrl = folderCoverUrl;
      }
    }
  }

  return entries.sort((a, b) => {
    if (a.isDirectory !== b.isDirectory) return a.isDirectory ? -1 : 1;
    return a.name.localeCompare(b.name);
  });
}
