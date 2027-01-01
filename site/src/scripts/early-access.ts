import { check, send, teamSizes, type Answers, type Field } from '../lib/early-access';

const form = document.querySelector<HTMLFormElement>('[data-request]');
const done = document.querySelector<HTMLElement>('[data-done]');
if (form && done) start(form, done);

function start(form: HTMLFormElement, done: HTMLElement) {
  const button = form.querySelector<HTMLButtonElement>('[data-send]');
  const failed = form.querySelector<HTMLElement>('[data-failed]');
  if (!button || !failed) return;
  const label = button.textContent;
  const { url, key } = form.dataset;
  /** Only fields somebody has finished with are judged, and everything after the first try. */
  const seen = new Set<Field>();
  let sending = false;

  const read = (): Answers => {
    const data = new FormData(form);
    const text = (name: string) => (data.get(name) as string | null) ?? '';
    return {
      name: text('name'),
      email: text('email'),
      company: text('company'),
      handsOver: data.getAll('handsOver') as string[],
      teamSize: text('teamSize'),
      website: text('website'),
    };
  };

  /** Shows the problems of the fields in `seen` and returns the first field that has one. */
  const show = (): HTMLElement | null => {
    const problems = check(read());
    let first: HTMLElement | null = null;
    for (const box of form.querySelectorAll<HTMLElement>('[data-field]')) {
      const field = box.dataset['field'] as Field;
      const problem = seen.has(field) ? problems[field] : undefined;
      const error = box.querySelector('.error');
      if (error) error.textContent = problem ?? '';
      const inputs = box.querySelectorAll('input');
      for (const input of inputs) {
        if (problem) input.setAttribute('aria-invalid', 'true');
        else input.removeAttribute('aria-invalid');
      }
      if (problem) first ??= inputs[0] ?? null;
    }
    return first;
  };

  const say = (message: string, note = false) => {
    failed.classList.toggle('note', note);
    failed.textContent = message;
  };

  form.addEventListener('focusout', (e) => {
    const input = e.target as HTMLInputElement;
    const field = input.closest<HTMLElement>('.field')?.dataset['field'] as Field | undefined;
    // Passing through an empty field is not a mistake yet.
    if (!field || !input.value) return;
    seen.add(field);
    show();
  });
  form.addEventListener('input', () => {
    say('');
    show();
  });

  form.addEventListener('submit', (e) => {
    e.preventDefault();
    if (sending) return;
    for (const f of ['name', 'email', 'company', 'handsOver', 'teamSize'] as const) seen.add(f);
    say('');
    const first = show();
    if (first) {
      first.focus();
      return;
    }
    if (!url || !key) {
      say('Nothing was sent: sending is switched off in this preview.', true);
      return;
    }
    const answers = read();
    sending = true;
    // Not `disabled`: that would throw the keyboard back to the top of the page.
    button.setAttribute('aria-disabled', 'true');
    button.textContent = 'Sending…';
    void send({ url, key }, answers).then((result) => {
      sending = false;
      button.removeAttribute('aria-disabled');
      button.textContent = label;
      if (result.ok) thank(answers);
      else say(result.message);
    });
  });

  const thank = (a: Answers) => {
    const shown: Record<string, string> = {
      name: a.name.trim(),
      email: a.email.trim(),
      company: a.company.trim(),
      handsOver: a.handsOver.join(', '),
      teamSize: teamSizes.find((t) => t.value === a.teamSize)?.text ?? '',
    };
    for (const el of done.querySelectorAll<HTMLElement>('[data-show]')) {
      el.textContent = shown[el.dataset['show'] ?? ''] ?? '';
    }
    form.hidden = true;
    done.hidden = false;
    const title = done.querySelector<HTMLElement>('[data-thanks]');
    title?.focus({ preventScroll: true });
    // The form was much taller, so its end can be far below the receipt.
    if (done.getBoundingClientRect().top < 0) done.scrollIntoView({ block: 'start' });
  };

  done.querySelector('[data-edit]')?.addEventListener('click', () => {
    done.hidden = true;
    form.hidden = false;
    form.querySelector<HTMLElement>('#name')?.focus();
  });
}
