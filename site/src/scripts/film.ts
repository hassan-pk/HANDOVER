/** Plays the film where its picture was. It is fetched on this click, and not before. */
type WithConnection = Navigator & { connection?: { saveData?: boolean; effectiveType?: string } };

const link = document.querySelector<HTMLAnchorElement>('[data-film]');
link?.addEventListener('click', (e) => {
  if (e.metaKey || e.ctrlKey || e.shiftKey) return; // opening it in a tab of its own
  e.preventDefault();

  const connection = (navigator as WithConnection).connection;
  const slow = connection?.saveData === true || /2g|3g/.test(connection?.effectiveType ?? '');
  const wide = link.clientWidth * devicePixelRatio > 1400;

  const film = document.createElement('video');
  film.src = (wide && !slow && link.dataset['large']) || link.href;
  film.controls = true;
  film.playsInline = true;
  film.setAttribute('aria-label', 'Film: how Handover works, 40 seconds');
  const still = link.querySelector('img');
  if (still) film.poster = still.currentSrc;
  // If it cannot be played here, the browser may still be able to open the file.
  film.addEventListener('error', () => location.assign(link.href), { once: true });

  link.replaceWith(film);
  film.focus();
  film.play().catch(() => undefined); // the controls are there
});
