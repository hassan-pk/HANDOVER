import { plans } from '../config/plans';
import { fitPlan, readCount } from '../lib/plans';

const form = document.querySelector<HTMLFormElement>('[data-calc]');
const answer = form?.querySelector('[data-answer]');
const why = form?.querySelector('[data-why]');

if (form && answer && why) {
  const update = () => {
    const data = new FormData(form);
    const items = readCount(data.get('items') as string, 0);
    const people = readCount(data.get('people') as string, 1);
    const fit = items === null || people === null ? null : fitPlan(plans, items, people);
    answer.textContent = fit ? `${fit.plan.name} fits` : 'How big is your shelf?';
    why.textContent = fit ? fit.why : 'Enter both numbers to see your plan.';
    for (const card of document.querySelectorAll<HTMLElement>('[data-plan]')) {
      card.classList.toggle('on', card.dataset['plan'] === fit?.plan.id);
    }
  };
  form.addEventListener('input', update);
  form.addEventListener('submit', (e) => e.preventDefault());
  // The browser may have kept numbers from an earlier visit.
  update();
}

const period = document.querySelector('[data-period]');
period?.addEventListener('click', (e) => {
  const button = (e.target as Element).closest('button');
  if (!button) return;
  for (const b of period.querySelectorAll('button')) {
    b.setAttribute('aria-pressed', String(b === button));
  }
  for (const price of document.querySelectorAll<HTMLElement>('[data-price]')) {
    price.hidden = price.dataset['price'] !== button.value;
  }
});
