const menu = document.querySelector<HTMLDetailsElement>('[data-menu]');
if (menu) {
  const button = menu.querySelector('summary');
  const close = () => (menu.open = false);

  document.addEventListener('keydown', (e) => {
    if (e.key !== 'Escape' || !menu.open) return;
    // Someone who is inside the menu goes back to its button; anyone else keeps their place.
    const inside = menu.contains(document.activeElement);
    close();
    if (inside) button?.focus();
  });
  document.addEventListener('pointerdown', (e) => {
    if (menu.open && !menu.contains(e.target as Node)) close();
  });
  menu.addEventListener('focusout', (e) => {
    if (e.relatedTarget && !menu.contains(e.relatedTarget as Node)) close();
  });
  // "How it works" can lead to a place on the page that is already open.
  menu.addEventListener('click', (e) => {
    if ((e.target as Element).closest('a')) close();
  });
}
