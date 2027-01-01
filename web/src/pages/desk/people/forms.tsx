import { useRef, useState } from 'react';
import { useDesk } from '../../../desk/deskContext';
import type { Company, CompanyKind, Contact } from '../../../desk/types';
import { Button, Dialog, FilterTabs, SelectField, TextField } from '../../../desk/ui';
import { isValidDate } from '../../../lib/dates';

const KINDS = [
  { value: 'contractor', label: 'Contractor' },
  { value: 'client', label: 'Client' },
  { value: 'supplier', label: 'Supplier' },
] as const;

const EMAIL = /^\S+@\S+\.\S+$/;
const emailError = (email: string) =>
  email.trim() && !EMAIL.test(email.trim())
    ? 'The address is not complete. It looks like name@company.com.'
    : undefined;
const orNull = (text: string) => text.trim() || null;

/** Saves, shows a failure next to the buttons and closes when it worked. */
function useSave(onClose: () => void) {
  const { run } = useDesk();
  const [busy, setBusy] = useState(false);
  const [tried, setTried] = useState(false);
  const [failure, setFailure] = useState<string>();
  async function save<T>(
    valid: boolean,
    change: () => Promise<T>,
    done: string,
  ): Promise<T | null> {
    setTried(true);
    setFailure(undefined);
    if (!valid) return null;
    setBusy(true);
    const result = await run(change, { done, quiet: true });
    setBusy(false);
    if (!result.ok) {
      const { title, description } = result.error;
      setFailure([title, description].filter(Boolean).join(' '));
      return null;
    }
    onClose();
    return result.value;
  }
  return { busy, tried, failure, save };
}

function Failure({ text }: { text: string | undefined }) {
  return (
    <div role="alert">
      {text && <p className="rounded-control bg-orange-50 px-4 py-3 font-semibold">{text}</p>}
    </div>
  );
}

/** A new company with the person to talk to, or the details of an existing one. */
export function CompanyDialog({
  open,
  company,
  onClose,
  onSaved,
}: {
  open: boolean;
  company?: Company | undefined;
  onClose: () => void;
  onSaved?: (id: string) => void;
}) {
  // The form is mounted with the dialog's content, so it always starts from the current values.
  return open ? <CompanyForm {...{ company, onClose, onSaved }} /> : null;
}

function CompanyForm({
  company,
  onClose,
  onSaved,
}: {
  company?: Company | undefined;
  onClose: () => void;
  onSaved?: ((id: string) => void) | undefined;
}) {
  const { api, organizationId } = useDesk();
  const { busy, tried, failure, save } = useSave(onClose);
  const [name, setName] = useState(company?.name ?? '');
  const [kind, setKind] = useState<CompanyKind>(company?.kind ?? 'contractor');
  const [about, setAbout] = useState(company?.about ?? '');
  const [since, setSince] = useState(company?.since ?? '');
  const [person, setPerson] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  // Saved before the person could not be: trying again must not add the company twice.
  const made = useRef(company?.id);
  const mailProblem = emailError(email);
  const personMissing = !person.trim() && Boolean(email.trim() || phone.trim());

  async function submit() {
    const id = await save(
      Boolean(name.trim()) && !mailProblem && !personMissing && (!since || isValidDate(since)),
      async () => {
        const companyId = await api.saveCompany(organizationId, {
          ...(made.current ? { id: made.current } : {}),
          name: name.trim(),
          kind,
          about: orNull(about),
          since: since || null,
        });
        made.current = companyId;
        if (person.trim()) {
          await api.saveContact(organizationId, {
            companyId,
            name: person.trim(),
            email: orNull(email),
            phone: orNull(phone),
          });
        }
        return companyId;
      },
      company ? 'Saved' : `${name.trim()} added`,
    );
    if (id) onSaved?.(id);
  }

  return (
    <Dialog
      open
      onClose={onClose}
      locked={busy}
      side="right"
      title={company ? 'Edit company' : 'Add a company'}
      onSubmit={() => void submit()}
      footer={
        <>
          <Button type="submit" busy={busy}>
            {company ? 'Save' : 'Add company'}
          </Button>
          <Button look="quiet" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
        </>
      }
    >
      <FilterTabs
        label="What they are"
        size="sm"
        on="white"
        tabs={KINDS}
        value={kind}
        onChange={setKind}
      />
      <TextField
        label="Company name"
        value={name}
        onChange={setName}
        maxLength={120}
        error={tried && !name.trim() ? 'Enter the name of the company.' : undefined}
      />
      <TextField
        label="What they do for you"
        optional
        value={about}
        onChange={setAbout}
        maxLength={200}
        placeholder="Electrical work, Spandau site"
      />
      <TextField
        label="Working together since"
        optional
        type="date"
        value={since}
        onChange={setSince}
      />
      {!company && (
        <fieldset className="flex flex-col gap-5 rounded-[20px] bg-canvas p-5">
          <legend className="float-left mb-1 text-lg font-bold">Who you talk to there</legend>
          <TextField
            label="Name"
            optional
            value={person}
            onChange={setPerson}
            maxLength={120}
            error={tried && personMissing ? 'Enter a name for this address.' : undefined}
          />
          <TextField
            label="Email"
            optional
            type="email"
            value={email}
            onChange={setEmail}
            hint="For reminders and signing links."
            error={tried ? mailProblem : undefined}
          />
          <TextField
            label="Phone"
            optional
            type="tel"
            value={phone}
            onChange={setPhone}
            maxLength={40}
          />
        </fieldset>
      )}
      <Failure text={failure} />
    </Dialog>
  );
}

/** Someone outside the organization who can borrow items. */
export function ContactDialog({
  open,
  contact,
  companyId,
  onClose,
  onSaved,
}: {
  open: boolean;
  contact?: Contact | undefined;
  /** Preselects the company for a new person. */
  companyId?: string | undefined;
  onClose: () => void;
  onSaved?: (id: string) => void;
}) {
  return open ? <ContactForm {...{ contact, companyId, onClose, onSaved }} /> : null;
}

function ContactForm({
  contact,
  companyId,
  onClose,
  onSaved,
}: {
  contact?: Contact | undefined;
  companyId?: string | undefined;
  onClose: () => void;
  onSaved?: ((id: string) => void) | undefined;
}) {
  const { data, api, organizationId } = useDesk();
  const { busy, tried, failure, save } = useSave(onClose);
  const [name, setName] = useState(contact?.name ?? '');
  const [company, setCompany] = useState(contact?.companyId ?? companyId ?? '');
  const [title, setTitle] = useState(contact?.title ?? '');
  const [email, setEmail] = useState(contact?.email ?? '');
  const [phone, setPhone] = useState(contact?.phone ?? '');
  const mailProblem = emailError(email);
  const companies = data.companies
    .filter((c) => !c.archivedAt || c.id === contact?.companyId)
    .sort((a, b) => a.name.localeCompare(b.name));

  async function submit() {
    const id = await save(
      Boolean(name.trim()) && !mailProblem,
      () =>
        api.saveContact(organizationId, {
          ...(contact ? { id: contact.id } : {}),
          name: name.trim(),
          companyId: company || null,
          title: orNull(title),
          email: orNull(email),
          phone: orNull(phone),
        }),
      contact ? 'Saved' : `${name.trim()} added`,
    );
    if (id) onSaved?.(id);
  }

  return (
    <Dialog
      open
      onClose={onClose}
      locked={busy}
      side="right"
      title={contact ? 'Edit person' : 'Add a person'}
      {...(contact
        ? {}
        : { description: 'Someone outside your team. They sign with a link, without an account.' })}
      onSubmit={() => void submit()}
      footer={
        <>
          <Button type="submit" busy={busy}>
            {contact ? 'Save' : 'Add person'}
          </Button>
          <Button look="quiet" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
        </>
      }
    >
      <TextField
        label="Name"
        value={name}
        onChange={setName}
        maxLength={120}
        error={tried && !name.trim() ? 'Enter their name.' : undefined}
      />
      <SelectField label="Company" value={company} onChange={setCompany}>
        <option value="">No company</option>
        {companies.map((c) => (
          <option key={c.id} value={c.id}>
            {c.name}
          </option>
        ))}
      </SelectField>
      <TextField
        label="What they do"
        optional
        value={title}
        onChange={setTitle}
        maxLength={120}
        placeholder="Owner, electrician"
      />
      <TextField
        label="Email"
        optional
        type="email"
        value={email}
        onChange={setEmail}
        hint="For reminders and signing links."
        error={tried ? mailProblem : undefined}
      />
      <TextField
        label="Phone"
        optional
        type="tel"
        value={phone}
        onChange={setPhone}
        maxLength={40}
      />
      <Failure text={failure} />
    </Dialog>
  );
}
