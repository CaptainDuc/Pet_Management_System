import React from 'react';

const studioPages = new Set(['/#dich-vu', '/#gio-cham-soc', '/#dat-lich', '/dashboard?tab=bookings&book=1']);

function usable(url) {
  if (studioPages.has(url)) return true;
  try {
    const link = new URL(url);
    return link.protocol === 'https:' && !link.username && !link.password;
  } catch {
    return false;
  }
}

export default function ChatSources({ sources }) {
  const links = sources?.filter(source => usable(source.url));
  if (!links?.length) return null;
  return <p className="mt-2 text-xs">Nguồn: {links.map((source, i) => <React.Fragment key={source.url}>
    {i > 0 && ', '}<a className="underline" href={source.url} target="_blank" rel="noopener noreferrer">{source.label}</a>
  </React.Fragment>)}</p>;
}
