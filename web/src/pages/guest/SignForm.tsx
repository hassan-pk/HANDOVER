import { useEffect, useId, useRef, useState, type Ref } from 'react';
import type { GuestApi } from '../../desk/api';
import type { GuestView } from '../../desk/types';
import { TextArea, TextField } from '../../desk/ui/Field';
import { friendly } from '../../lib/errors';
import { CONDITION_LABEL } from '../../lib/format';
import { ConditionSlider } from './ConditionSlider';
import { keepDraft, type Draft } from './draft';
import type { ProblemKind } from './problemKind';
import type { ReceiptData } from './receipt';
import { TopLine } from './Shell';
import { SignaturePad } from './SignaturePad';
import { isSigned, signaturePng, typedPng } from './signature';
import { SlideToAccept } from './SlideToAccept';
import { Thread } from './Thread';
import { isWorse, longDay } from './words';

const OUTLINE = 'outline-3 outline-error-700';
const NOTE_MAX = 1000;
const NAME_MAX = 120;

const link = 'min-h-11 font-semibold text-blue hover:text-blue-deep disabled:text-ink-muted';

export function SignForm({
  token,
  view,
  api,
  demo,
  initial,
  onSigned,
  onProblem,
}: {
  token: string;
  view: GuestView;
  api: GuestApi;
  demo: boolean;
  initial: Draft;
  onSigned: (receipt: ReceiptData) => void;
  onProblem: (kind: ProblemKind) => void;
}) {
  const [draft, setDraft] = useState(initial);
  const [busy, setBusy] = useState(false);
  const [tried, setTried] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const online = useOnline();
  // An answer that got lost may still have been recorded, so the next refusal is checked first.
  const lostAnswer = useRef(false);
  const nameRef = useRef<HTMLInputElement>(null);
  const signRef = useRef<HTMLElement>(null);
  const ids = { recorded: useId(), sign: useId(), signError: useId() };

  const out = view.kind === 'out';
  const name = (draft.how === 'type' ? draft.typed : draft.name).trim();
  const needsName = name.length < (draft.how === 'type' ? 2 : 1);
  const needsSignature = draft.how === 'draw' && !isSigned(draft.strokes);
  const ready = !needsName && !needsSignature;
  const lender = view.lenderName.trim().split(/\s+/)[0] ?? view.lenderName;

  function change(patch: Partial<Draft>) {
    const next = { ...draft, ...patch };
    setDraft(next);
    setError(null);
    keepDraft(token, next);
  }

  async function accept() {
    setTried(true);
    if (!ready) {
      if (needsName) nameRef.current?.focus();
      else {
        signRef.current?.focus({ preventScroll: true });
        signRef.current?.scrollIntoView({ block: 'center' });
      }
      return;
    }
    const signature = draft.how === 'draw' ? signaturePng(draft.strokes) : typedPng(name);
    const note = draft.note.trim();
    const done = (signedAt: string) => {
      keepDraft(token, null);
      onSigned({ view, signedAt, own: { name, condition: draft.condition, note, signature } });
    };
    setBusy(true);
    setError(null);
    try {
      await api.sign(token, { name, signature, condition: draft.condition, ...(note && { note }) });
      done(new Date().toISOString());
    } catch (e) {
      const code = friendly(e).code;
      if (code === 'LINK_USED') {
        const now = await api.view(token).catch(() => null);
        if (lostAnswer.current) {
          // Ours, sent a moment ago: the link works once and only its answer went missing.
          done(now?.signedAt ?? new Date().toISOString());
        } else if (now?.signedAt) {
          keepDraft(token, null);
          onSigned({ view: now, signedAt: now.signedAt, own: null });
        } else onProblem('used');
      } else if (code === 'LINK_EXPIRED') onProblem('expired');
      else if (code === 'LINK_INVALID') onProblem('invalid');
      else {
        lostAnswer.current ||= code === 'NETWORK';
        setError(e);
        setBusy(false);
      }
    }
  }

  const problem = error == null ? null : friendly(error);
  const offline = problem?.code === 'NETWORK' || !online;

  return (
    <div className="min-h-dvh bg-white text-ink lg:grid lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)]">
      <header className="rounded-b-[32px] bg-blue px-5 pt-5 pb-7 text-white lg:rounded-none lg:px-[clamp(40px,4vw,72px)] lg:pt-9">
        <div className="flex flex-col gap-7 lg:sticky lg:top-9 lg:min-h-[calc(100dvh-72px)]">
          <TopLine demo={demo} />
          <div className="mx-auto flex w-full max-w-md flex-col gap-5 lg:my-auto lg:max-w-xl lg:gap-10 lg:pb-16">
            <Thread view={view} />
            <div className="text-center lg:text-left">
              <h1 className="text-[32px] leading-[1.05] font-extrabold tracking-tight text-balance break-words lg:text-[56px] lg:leading-none">
                {out ? 'Take over' : 'Give back'} {view.itemName}?
              </h1>
              <p className="mt-3 text-[17px] text-pretty lg:mt-5 lg:text-xl">
                {out ? (
                  <>
                    {view.lenderName} from {view.organizationName} lends it to you until{' '}
                    <strong className="font-bold">{longDay(view.dueOn)}</strong>.
                  </>
                ) : (
                  <>
                    {view.lenderName} takes it back for {view.organizationName}. It is due on{' '}
                    {longDay(view.dueOn)}.
                  </>
                )}
              </p>
              {view.itemTag && (
                <p className="mt-3 inline-block rounded-[10px] bg-blue-deep px-3 py-1 font-semibold">
                  {view.itemTag}
                </p>
              )}
            </div>
          </div>
        </div>
      </header>

      <main className="mx-auto flex w-full max-w-[560px] flex-col gap-8 px-5 pt-7 pb-8 lg:justify-center lg:gap-9 lg:py-14">
        <section aria-labelledby={ids.recorded + 'h'} className="flex flex-col gap-3">
          <h2 id={ids.recorded + 'h'} className="text-xl font-bold">
            {out ? 'Check its condition' : 'How do you give it back?'}
          </h2>
          <ConditionSlider
            value={draft.condition}
            onChange={(condition) => change({ condition })}
            disabled={busy}
            describedBy={ids.recorded}
          />
          <p id={ids.recorded} className="text-ink-soft" aria-live="polite">
            {isWorse(draft.condition, view.condition)
              ? `${out ? view.organizationName : 'The record'} says ${CONDITION_LABEL[view.condition].toLowerCase()}. Write below what is different.`
              : `${out ? view.organizationName : 'It was'} recorded ${out ? 'it ' : ''}as ${CONDITION_LABEL[view.condition].toLowerCase()}. Move the point if that’s not what you see.`}
          </p>
          <TextArea
            label="Scratches, missing parts, anything else?"
            optional
            rows={2}
            maxLength={NOTE_MAX}
            value={draft.note}
            disabled={busy}
            onChange={(note) => change({ note })}
            className="mt-1"
          />
        </section>

        <section
          ref={signRef}
          tabIndex={-1}
          aria-labelledby={ids.sign}
          className="flex flex-col gap-3 outline-none"
        >
          <div className="flex items-center justify-between gap-4">
            <h2 id={ids.sign} className="text-xl font-bold">
              Sign here
            </h2>
            {draft.how === 'draw' && draft.strokes.length > 0 && (
              <button
                type="button"
                className={link}
                disabled={busy}
                onClick={() => change({ strokes: [] })}
              >
                Clear
              </button>
            )}
          </div>
          {draft.how === 'draw' ? (
            <>
              <TextField
                ref={nameRef}
                label="Your name"
                autoComplete="name"
                maxLength={NAME_MAX}
                value={draft.name}
                disabled={busy}
                onChange={(next) => change({ name: next })}
                error={tried && needsName ? 'Enter your name.' : undefined}
              />
              <SignaturePad
                strokes={draft.strokes}
                onChange={(strokes) => change({ strokes })}
                disabled={busy}
                invalid={tried && needsSignature}
                describedBy={tried && needsSignature ? ids.signError : undefined}
              />
            </>
          ) : (
            // Starts empty: typing the name is the act of signing.
            <TypedName
              inputRef={nameRef}
              value={draft.typed}
              disabled={busy}
              error={tried && needsName ? 'Type your full name to sign.' : undefined}
              onChange={(typed) => change({ typed })}
            />
          )}
          {tried && needsSignature && (
            <p id={ids.signError} role="alert" className="font-semibold text-error-700">
              Sign in the field, or type your name instead.
            </p>
          )}
          <button
            type="button"
            className={`${link} self-start`}
            disabled={busy}
            onClick={() => change({ how: draft.how === 'draw' ? 'type' : 'draw' })}
          >
            {draft.how === 'draw' ? 'Type your name instead' : 'Draw your signature instead'}
          </button>
        </section>

        <section className="flex flex-col gap-4">
          <p className="text-pretty text-ink-soft">
            {view.organizationName} keeps your name, your signature, the time, the condition and
            your note. Nobody can change them afterwards. If something isn’t right, don’t sign and
            talk to {lender}.
          </p>
          {(offline || problem) && (
            <div
              role="alert"
              className={`rounded-[20px] px-5 py-4 ${offline ? 'bg-yellow-100' : 'bg-orange-50'}`}
            >
              <strong className="block font-semibold">
                {offline
                  ? online
                    ? 'The connection was lost'
                    : 'You’re offline'
                  : problem?.code === 'LOAN_STATE'
                    ? 'This can’t be signed right now'
                    : problem?.title}
              </strong>
              {offline
                ? online
                  ? 'Everything you filled in is still here. Try again.'
                  : 'Everything you filled in stays here. Sign once you’re back online.'
                : `${problem?.description ?? ''} Everything you filled in is still here.`}
            </div>
          )}
          <SlideToAccept
            label={out ? 'Slide to accept' : 'Slide to give back'}
            buttonLabel={out ? 'Accept without sliding' : 'Give back without sliding'}
            ready={ready}
            busy={busy}
            onAccept={() => void accept()}
          />
        </section>
      </main>
    </div>
  );
}

function TypedName({
  inputRef,
  value,
  disabled,
  error,
  onChange,
}: {
  inputRef: Ref<HTMLInputElement>;
  value: string;
  disabled: boolean;
  error: string | undefined;
  onChange: (value: string) => void;
}) {
  const id = useId();
  return (
    <div className={`rounded-[28px] bg-canvas px-6 pt-5 pb-6 ${error ? OUTLINE : ''}`}>
      <label htmlFor={id} className="font-semibold">
        Type your full name
      </label>
      <input
        ref={inputRef}
        id={id}
        value={value}
        disabled={disabled}
        maxLength={NAME_MAX}
        autoComplete="name"
        autoCapitalize="words"
        spellCheck={false}
        aria-invalid={error ? true : undefined}
        aria-describedby={`${id}-note`}
        onChange={(e) => onChange(e.target.value)}
        className="mt-2 h-14 w-full rounded-none border-b-2 border-[#8b95b3] bg-transparent text-3xl font-medium italic outline-none focus:border-blue"
      />
      <p
        id={`${id}-note`}
        className={`mt-2 text-[15px] ${error ? 'font-semibold text-error-700' : 'text-ink-soft'}`}
      >
        {error ?? 'It counts as your signature.'}
      </p>
    </div>
  );
}

function useOnline(): boolean {
  const [online, setOnline] = useState(() => navigator.onLine);
  useEffect(() => {
    const update = () => setOnline(navigator.onLine);
    window.addEventListener('online', update);
    window.addEventListener('offline', update);
    return () => {
      window.removeEventListener('online', update);
      window.removeEventListener('offline', update);
    };
  }, []);
  return online;
}
