/**
 * The sample company of the approved screens: Nordbau GmbH in Berlin on Monday, 4 January 2027.
 * People, companies and numbers are made up; phone numbers are 555 and addresses example.com.
 */
import type {
  Case,
  Company,
  Contact,
  DeskData,
  Entry,
  GuestSignature,
  Item,
  Loan,
  Staff,
} from './types';

export const DEMO_TODAY = '2027-01-04';
export const DEMO_ORG_ID = 'demo-nordbau';

/** `?demo=empty` and so on: states that a working sample does not show. */
export type DemoScenario = 'sample' | 'empty' | 'member' | 'long';

const at = (day: string, time = '10:00') =>
  new Date(`${day}T${time}:00${/-0[4-9]-|-10-/.test(day) ? '+02:00' : '+01:00'}`).toISOString();

const staff = (
  memberId: string,
  name: string,
  role: Staff['role'],
  title: string,
  department: string,
): Staff => ({
  memberId,
  name,
  email: `${name.split(' ')[0]?.toLowerCase() ?? memberId}@example.com`,
  role,
  title,
  department,
});

const STAFF: Staff[] = [
  staff('sara', 'Sara Haddad', 'admin', 'Operations manager', 'Office'),
  staff('omar', 'Omar Said', 'member', 'Site manager', 'Sites'),
  staff('lena', 'Lena Fischer', 'manager', 'Office manager', 'Office'),
  staff('daniel', 'Daniel Meyer', 'manager', 'Foreman', 'Sites'),
  staff('jonas', 'Jonas Weber', 'member', 'Technician', 'Sites'),
  staff('mia', 'Mia Krüger', 'member', 'Site engineer', 'Sites'),
];

const company = (
  id: string,
  name: string,
  kind: Company['kind'],
  about: string,
  since: string,
): Company => ({ id, name, kind, about, since, archivedAt: null });

const COMPANIES: Company[] = [
  company(
    'klein-elektro',
    'Klein Elektro',
    'contractor',
    'Electrical work, Spandau site',
    '2026-03-02',
  ),
  company(
    'malerei-yilmaz',
    'Malerei Yilmaz',
    'contractor',
    'Painting and drying, all sites',
    '2025-06-16',
  ),
  company(
    'haus-morgen',
    'Haus Morgen Immobilien',
    'client',
    'Viewings for the flats on Main Street 12',
    '2026-02-09',
  ),
  company('autohaus-lindner', 'Autohaus Lindner', 'supplier', 'Car repairs', '2024-09-02'),
  company('baer-werkzeug', 'Bär Werkzeugservice', 'supplier', 'Tool repairs', '2025-01-20'),
  company('messtechnik-nord', 'Messtechnik Nord', 'supplier', 'Calibration', '2025-11-03'),
];

const contact = (
  id: string,
  companyId: string,
  name: string,
  title: string,
  phone: string | null,
  email: string | null = `${name.split(' ')[0]?.toLowerCase() ?? id}@example.com`,
): Contact => ({ id, companyId, name, title, email, phone });

const CONTACTS: Contact[] = [
  contact('petra', 'klein-elektro', 'Petra Klein', 'Owner', '030 555 0142'),
  contact('tim', 'klein-elektro', 'Tim Roth', 'Electrician', null, null),
  contact('emre', 'malerei-yilmaz', 'Emre Yilmaz', 'Owner', '030 555 0118'),
  contact('tobias', 'haus-morgen', 'Tobias Brandt', 'Letting agent', '030 555 0126'),
  contact('anke', 'autohaus-lindner', 'Anke Lindner', 'Workshop', '030 555 0155'),
  contact('ralf', 'baer-werkzeug', 'Ralf Bär', 'Owner', '030 555 0177'),
  contact('ines', 'messtechnik-nord', 'Ines Nord', 'Laboratory', '030 555 0163'),
];

const itemId = (tag: string) => `item-${tag.toLowerCase()}`;

/** Looks random and stays the same between loads. */
function qrToken(tag: string): string {
  let seed = Array.from(tag).reduce((sum, c) => (Math.imul(sum, 31) + c.charCodeAt(0)) >>> 0, 7);
  const letters = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789';
  return Array.from({ length: 22 }, () => {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
    return letters[(seed >>> 8) % letters.length];
  }).join('');
}

function item(tag: string, name: string, category: string, more: Partial<Item> = {}): Item {
  return {
    id: itemId(tag),
    name,
    tag,
    category,
    status: more.holderMemberId || more.holderContactId ? 'assigned' : (more.status ?? 'available'),
    condition: 'good',
    locationName: 'Berlin office',
    holderMemberId: null,
    holderContactId: null,
    heldSince: null,
    warrantyUntil: null,
    qrToken: qrToken(tag),
    ...more,
  };
}

const withStaff = (holderMemberId: string, since: string): Partial<Item> => ({
  holderMemberId,
  heldSince: at(since),
});
const withContact = (holderContactId: string, since: string): Partial<Item> => ({
  holderContactId,
  heldSince: at(since),
});
const store: Partial<Item> = { locationName: 'Spandau store' };

/** 48 items: 26 in stock, 11 with staff, 4 with contractors, 3 with clients, 4 in repair. */
const ITEMS: Item[] = [
  item('LAP-0019', 'ThinkPad T14', 'Laptop', withStaff('jonas', '2024-08-01')),
  item('PHN-0006', 'Pixel 9', 'Phone', { ...withStaff('jonas', '2026-05-11'), condition: 'new' }),
  item('KEY-0008', 'Office key', 'Key', withStaff('jonas', '2024-08-01')),
  item('KEY-0011', 'Tool store key', 'Key', withStaff('jonas', '2025-02-17')),
  item('TL-0011', 'Makita drill', 'Tool', withStaff('daniel', '2026-12-28')),
  item('PHN-0003', 'Pixel 8', 'Phone', withStaff('daniel', '2025-03-03')),
  item('LAP-0042', 'MacBook Pro 14', 'Laptop', {
    ...withStaff('omar', '2026-02-02'),
    warrantyUntil: '2028-02-01',
  }),
  item('TAB-0009', 'iPad Air', 'Tablet', {
    ...withStaff('omar', '2027-01-02'),
    warrantyUntil: '2027-06-30',
  }),
  item('KEY-0003', 'Office key', 'Key', withStaff('omar', '2025-09-01')),
  item('LAP-0027', 'ThinkPad X1', 'Laptop', withStaff('lena', '2025-05-05')),
  item('KEY-0002', 'Office key', 'Key', withStaff('lena', '2023-10-02')),

  item('TL-0007', 'Hilti TE 30', 'Tool', withContact('petra', '2026-12-18')),
  item('TL-0012', 'Laser level', 'Tool', withContact('tim', '2026-12-31')),
  item('TL-0018', 'Dehumidifier', 'Tool', withContact('emre', '2026-12-28')),
  item('TL-0021', 'Paint sprayer', 'Tool', withContact('emre', '2026-12-31')),
  item('KEY-0014', 'Show key', 'Key', withContact('tobias', '2026-12-30')),
  item('TAB-0004', 'Site tablet', 'Tablet', withContact('tobias', '2026-12-28')),
  item('KEY-0015', 'Show key', 'Key', withContact('tobias', '2026-12-21')),

  item('CAR-0001', 'VW Transporter', 'Vehicle', {
    status: 'maintenance',
    condition: 'damaged',
    warrantyUntil: '2025-03-31',
  }),
  item('TL-0016', 'Stihl MS 261', 'Tool', {
    status: 'maintenance',
    condition: 'unusable',
    warrantyUntil: '2027-05-31',
    ...store,
  }),
  item('MON-0004', 'Dell U2723', 'Monitor', {
    status: 'maintenance',
    condition: 'poor',
    warrantyUntil: '2027-11-30',
  }),
  item('TL-0013', 'Bosch laser', 'Tool', {
    status: 'maintenance',
    condition: 'fair',
    warrantyUntil: '2026-08-31',
  }),

  item('CAM-0002', 'Canon EOS R6', 'Camera', { warrantyUntil: '2027-09-30' }),
  item('CAM-0005', 'Sony A7 IV', 'Camera'),
  item('TL-0024', 'Ladder', 'Tool', store),
  item('LAP-0044', 'ThinkPad T14', 'Laptop', { condition: 'new', warrantyUntil: '2029-12-31' }),
  item('KEY-0021', 'Access card', 'Key', { condition: 'new' }),
  item('PHN-0009', 'Pixel 9', 'Phone', { condition: 'new', warrantyUntil: '2028-10-31' }),
  item('PHN-0004', 'Galaxy A55', 'Phone'),
  item('LAP-0031', 'MacBook Air 13', 'Laptop', { warrantyUntil: '2027-03-31' }),
  item('LAP-0036', 'ThinkPad T14', 'Laptop', { condition: 'fair' }),
  item('TAB-0006', 'iPad Air', 'Tablet'),
  item('CAM-0007', 'GoPro Hero 12', 'Camera'),
  item('MON-0002', 'Dell U2723', 'Monitor'),
  item('MON-0006', 'LG UltraFine 27', 'Monitor'),
  item('AUD-0001', 'Jabra headset', 'Audio'),
  item('AUD-0003', 'Jabra headset', 'Audio'),
  item('TL-0002', 'Cable tester', 'Tool', store),
  item('TL-0004', 'Angle grinder', 'Tool', { condition: 'fair', ...store }),
  item('TL-0005', 'Makita drill', 'Tool', store),
  item('TL-0009', 'Circular saw', 'Tool', store),
  item('TL-0014', 'Measuring wheel', 'Tool', store),
  item('TL-0019', 'Site floodlight', 'Lighting', store),
  item('TL-0020', 'Site floodlight', 'Lighting', store),
  item('TL-0023', 'Scaffold tower', 'Tool', store),
  item('KEY-0005', 'Tool store key', 'Key'),
  item('KEY-0017', 'Show key', 'Key'),
  item('CAR-0003', 'VW Caddy', 'Vehicle', { warrantyUntil: '2028-04-30' }),
];

let loanNumber = 0;
function loan(
  tag: string,
  who: { memberId: string } | { contactId: string },
  status: Loan['status'],
  startsOn: string,
  dueOn: string,
  purpose: string | null,
  more: Partial<Loan> & { back?: string } = {},
): Loan {
  loanNumber += 1;
  const started = status === 'out' || status === 'back';
  const { back, ...rest } = more;
  const memberId = 'memberId' in who ? who.memberId : null;
  return {
    id: `loan-${loanNumber}`,
    assetId: itemId(tag),
    memberId,
    contactId: 'contactId' in who ? who.contactId : null,
    status,
    startsOn,
    dueOn,
    purpose,
    createdByMemberId: 'sara',
    note: null,
    outAt: started ? at(startsOn, '08:30') : null,
    backAt: back ? at(back, '16:10') : null,
    conditionOut: started ? 'good' : null,
    conditionBack: back ? 'good' : null,
    handoverId: null,
    createdAt: at(startsOn < DEMO_TODAY ? startsOn : '2026-12-30', '08:00'),
    ...rest,
  };
}

const PETRA = { contactId: 'petra' };
const TIM = { contactId: 'tim' };
const EMRE = { contactId: 'emre' };
const TOBIAS = { contactId: 'tobias' };
const byDaniel = { createdByMemberId: 'daniel' };
const byLena = { createdByMemberId: 'lena' };

const makeLoans = (): Loan[] => {
  loanNumber = 0;
  return [
    loan('TL-0007', PETRA, 'out', '2026-12-18', '2027-01-01', 'Spandau site', byDaniel),
    loan(
      'TL-0007',
      { memberId: 'daniel' },
      'approved',
      '2027-01-07',
      '2027-01-08',
      'Main Street 12',
    ),
    loan('TL-0018', EMRE, 'out', '2026-12-28', '2027-01-04', 'Drying the cellar'),
    loan('KEY-0014', TOBIAS, 'out', '2026-12-30', '2027-01-04', 'Viewings', byLena),
    loan('KEY-0014', TOBIAS, 'approved', '2027-01-11', '2027-01-12', 'Viewings', byLena),
    loan('TL-0021', EMRE, 'out', '2026-12-31', '2027-01-05', 'Stairwell'),
    loan(
      'CAM-0002',
      { memberId: 'daniel' },
      'asked',
      '2027-01-05',
      '2027-01-06',
      'Survey, Main Street 12',
      {
        ...byDaniel,
        createdAt: at('2027-01-04', '07:40'),
      },
    ),
    loan(
      'CAM-0002',
      { memberId: 'omar' },
      'asked',
      '2027-01-08',
      '2027-01-08',
      'Photos of the finished roof',
      {
        createdByMemberId: 'omar',
        createdAt: at('2027-01-03', '18:05'),
      },
    ),
    loan(
      'CAM-0002',
      { memberId: 'lena' },
      'approved',
      '2027-01-07',
      '2027-01-09',
      'Team photos',
      byLena,
    ),
    loan('TL-0012', TIM, 'out', '2026-12-31', '2027-01-07', 'Spandau site', byDaniel),
    loan('TAB-0004', TOBIAS, 'out', '2026-12-28', '2027-01-07', 'Floor plans on site', byLena),
    loan('TL-0011', { memberId: 'daniel' }, 'out', '2026-12-28', '2027-01-07', 'Main Street 12', {
      handoverId: 'demo-handover-1',
    }),
    loan('TL-0024', EMRE, 'ready', '2027-01-06', '2027-01-10', 'Stairwell'),
    loan('KEY-0015', TOBIAS, 'out', '2026-12-21', '2027-01-18', 'Viewings', byLena),
    loan('CAM-0005', { memberId: 'lena' }, 'back', '2026-12-28', '2026-12-31', 'Year-end photos', {
      ...byLena,
      back: '2026-12-31',
      handoverId: 'demo-handover-2',
    }),
    // Klein Elektro before: six of seven on time.
    loan('TL-0005', PETRA, 'back', '2026-03-09', '2026-03-13', 'Spandau site', {
      back: '2026-03-13',
    }),
    loan('TL-0024', TIM, 'back', '2026-05-04', '2026-05-08', 'Spandau site', {
      back: '2026-05-07',
    }),
    loan('TL-0019', PETRA, 'back', '2026-06-15', '2026-06-26', 'Spandau site', {
      back: '2026-06-26',
    }),
    loan('TL-0002', TIM, 'back', '2026-08-03', '2026-08-07', 'Spandau site', {
      back: '2026-08-07',
    }),
    loan('TL-0011', PETRA, 'back', '2026-09-14', '2026-09-19', 'Spandau site', {
      back: '2026-09-21',
      note: 'Petra had called ahead.',
    }),
    loan('TL-0002', TIM, 'back', '2026-11-02', '2026-11-09', 'Spandau site', {
      back: '2026-11-09',
    }),
    loan('TL-0013', PETRA, 'back', '2026-12-07', '2026-12-11', 'Spandau site', {
      ...byDaniel,
      back: '2026-12-11',
    }),
    // Others before.
    loan('TL-0018', EMRE, 'back', '2026-10-05', '2026-10-16', 'Attic', { back: '2026-10-16' }),
    loan('KEY-0017', TOBIAS, 'back', '2026-11-16', '2026-11-20', 'Viewings', {
      back: '2026-11-19',
    }),
  ];
};

const entry = (
  id: string,
  about: Partial<Pick<Entry, 'companyId' | 'contactId' | 'memberId'>>,
  kind: Entry['kind'],
  title: string,
  body: string | null,
  happenedAt: string,
  createdByMemberId = 'sara',
  validUntil: string | null = null,
): Entry => ({
  id,
  companyId: null,
  contactId: null,
  memberId: null,
  kind,
  title,
  body,
  validUntil,
  happenedAt,
  createdByMemberId,
  ...about,
});

const ENTRIES: Entry[] = [
  entry(
    'e1',
    { companyId: 'klein-elektro' },
    'call',
    'Daniel spoke to Tim',
    'The drill is still on site in Spandau. Daniel needs it himself on Thursday.',
    at('2027-01-04', '08:10'),
    'daniel',
  ),
  entry(
    'e2',
    { companyId: 'klein-elektro' },
    'message',
    'Petra asked for the drill',
    '“We need a rotary hammer for two weeks in Spandau. Is the Hilti free?”',
    at('2026-12-17', '11:20'),
    'daniel',
  ),
  entry(
    'e3',
    { companyId: 'klein-elektro' },
    'agreement',
    'Loan agreement signed',
    'Loans of up to 14 days. Damage is settled at repair cost.',
    at('2026-03-02', '14:00'),
    'sara',
    '2027-03-01',
  ),
  entry(
    'e4',
    { companyId: 'haus-morgen' },
    'message',
    'Tobias confirmed the viewings',
    'One show key comes back on Monday. The rest stays for the viewings.',
    at('2026-12-30', '15:30'),
    'lena',
  ),
  entry(
    'e5',
    { memberId: 'jonas' },
    'message',
    'Jonas confirmed his last day',
    'He is in the Berlin office until Friday at noon and brings everything.',
    at('2027-01-02', '12:15'),
  ),
  entry(
    'e6',
    { memberId: 'mia' },
    'message',
    'Mia returned her contract',
    'She starts on Monday, 11 January, and would like an Android phone.',
    at('2026-12-21', '09:45'),
    'lena',
  ),
  entry(
    'e7',
    { companyId: 'autohaus-lindner' },
    'call',
    'The van is in the workshop',
    'The door needs paint. It should be ready on Thursday.',
    at('2026-12-30', '16:40'),
  ),
  entry(
    'e8',
    { companyId: 'baer-werkzeug' },
    'message',
    'Price list for 2027',
    'Inspection of hand tools stays the same.',
    at('2026-12-22', '10:05'),
  ),
];

const repair = (
  id: string,
  tag: string,
  title: string,
  story: string,
  openedAt: string,
  more: Partial<Case>,
): Case => ({
  id,
  assetId: itemId(tag),
  title,
  story,
  discrepancyId: null,
  conditionBefore: 'good',
  conditionAfter: null,
  status: 'open',
  decision: null,
  decisionNote: null,
  costCents: null,
  currency: 'EUR',
  supplierId: null,
  dueOn: null,
  openedAt,
  closedAt: null,
  ...more,
});

const CASES: Case[] = [
  repair(
    'case-sleeve',
    'TAB-0009',
    'The iPad arrived without its sleeve',
    'Omar Said noted it when he accepted the iPad from Lena Fischer: “No sleeve in the bag”. The iPad itself is fine.',
    at('2027-01-02', '11:30'),
    { conditionAfter: 'good', discrepancyId: 'demo-discrepancy-1' },
  ),
  repair(
    'case-van',
    'CAR-0001',
    'The Transporter came back with a dented door',
    'Daniel drove it to Spandau. Lena noticed the sliding door when she checked it in.',
    at('2026-12-30', '16:20'),
    {
      conditionAfter: 'damaged',
      status: 'decided',
      decision: 'repair',
      decisionNote: 'Repair the door',
      costCents: 64000,
      supplierId: 'autohaus-lindner',
      dueOn: '2027-01-07',
    },
  ),
  repair(
    'case-saw',
    'TL-0016',
    'The chainsaw will not start',
    'The starter cord snapped on site. Nobody was hurt and the saw was put away.',
    at('2026-12-18', '15:00'),
    {
      conditionAfter: 'unusable',
      status: 'decided',
      decision: 'repair',
      decisionNote: 'Repair it here. The part is ordered.',
      costCents: 2800,
      dueOn: '2027-01-06',
    },
  ),
  repair(
    'case-monitor',
    'MON-0004',
    'The monitor flickers after ten minutes',
    'It happens on two desks with different cables, so the screen is at fault.',
    at('2026-12-14', '09:30'),
    {
      conditionAfter: 'poor',
      status: 'decided',
      decision: 'claim',
      decisionNote: 'Use the warranty',
      costCents: 0,
      dueOn: '2027-01-15',
    },
  ),
  repair(
    'case-laser',
    'TL-0013',
    'The laser level reads 4 mm off',
    'Klein Elektro noticed it against their own level. It was dropped earlier.',
    at('2026-12-11', '16:30'),
    {
      conditionAfter: 'fair',
      status: 'decided',
      decision: 'repair',
      decisionNote: 'Calibrate it. It comes back with a certificate.',
      costCents: 7500,
      supplierId: 'messtechnik-nord',
      dueOn: '2027-01-12',
    },
  ),
];

/** Every loan to an outside person was signed when it went out, and when it came back. */
function signaturesFor(loans: readonly Loan[]): GuestSignature[] {
  return loans.flatMap((l) => {
    const name = CONTACTS.find((c) => c.id === l.contactId)?.name;
    if (!name) return [];
    const sign = (kind: 'out' | 'back', signedAt: string): GuestSignature => ({
      id: `${l.id}-${kind}`,
      loanId: l.id,
      kind,
      signedName: name,
      signature: null,
      condition: 'good',
      note: null,
      signedAt,
    });
    return [
      ...(l.outAt ? [sign('out', l.outAt)] : []),
      ...(l.backAt ? [sign('back', l.backAt)] : []),
    ];
  });
}

export function demoData(scenario: DemoScenario = 'sample'): DeskData {
  const loans = makeLoans();
  const data: DeskData = structuredClone({
    today: DEMO_TODAY,
    me: STAFF[0] as Staff,
    organizationName: 'Nordbau GmbH',
    timeZone: 'Europe/Berlin',
    staff: STAFF,
    companies: COMPANIES,
    contacts: CONTACTS,
    items: ITEMS,
    loans,
    entries: ENTRIES,
    journeys: [
      {
        id: 'journey-jonas',
        kind: 'leaver',
        memberId: 'jonas',
        personName: 'Jonas Weber',
        onDate: '2027-01-08',
        place: 'Berlin office',
        meetingAt: null,
        doneAt: null,
        kit: [],
      },
      {
        id: 'journey-mia',
        kind: 'joiner',
        memberId: 'mia',
        personName: 'Mia Krüger',
        onDate: '2027-01-11',
        place: 'Berlin office',
        meetingAt: null,
        doneAt: null,
        kit: [
          { id: 'kit-1', label: 'Laptop', assetId: itemId('LAP-0044') },
          { id: 'kit-2', label: 'Access card', assetId: itemId('KEY-0021') },
          { id: 'kit-3', label: 'Phone', assetId: null },
        ],
      },
    ],
    cases: CASES,
    takeBacks: [],
    signatures: signaturesFor(loans),
  } satisfies DeskData);

  switch (scenario) {
    case 'empty':
      return {
        ...data,
        staff: [data.me],
        companies: [],
        contacts: [],
        items: [],
        loans: [],
        entries: [],
        journeys: [],
        cases: [],
        signatures: [],
      };
    case 'member': {
      // What the server gives a member: their own things, no companies and no repairs.
      const me = data.staff.find((s) => s.memberId === 'omar') ?? data.me;
      return {
        ...data,
        me,
        companies: [],
        contacts: [],
        loans: data.loans.filter((l) => l.memberId === me.memberId),
        entries: [],
        journeys: [],
        cases: [],
        signatures: [],
      };
    }
    case 'long':
      return lengthen(data);
    case 'sample':
      return data;
  }
}

/** Names as long as real ones get, to check that nothing breaks. */
function lengthen(data: DeskData): DeskData {
  const names: Record<string, string> = {
    sara: 'Maria Magdalena von und zu Haddad-Schwarzenbergerin',
    jonas: 'Karl-Theodor Maximilian Weber-Schulze-Delitzsch',
    daniel: 'Wolfeschlegelsteinhausenbergerdorff',
  };
  return {
    ...data,
    organizationName: 'Nordbau Hoch- und Tiefbaugesellschaft Berlin-Brandenburg mbH & Co. KG',
    me: { ...data.me, name: names.sara ?? data.me.name },
    staff: data.staff.map((s) => ({ ...s, name: names[s.memberId] ?? s.name })),
    journeys: data.journeys.map((j) => ({
      ...j,
      personName: names[j.memberId ?? ''] ?? j.personName,
    })),
    companies: data.companies.map((c) =>
      c.id === 'klein-elektro'
        ? { ...c, name: 'Elektroinstallationsfachbetrieb Klein, Roth & Söhne GmbH' }
        : c,
    ),
    items: data.items.map((i) =>
      i.tag === 'TL-0007'
        ? { ...i, name: 'Hilti TE 30-A36 cordless rotary hammer with dust removal system' }
        : i,
    ),
  };
}
