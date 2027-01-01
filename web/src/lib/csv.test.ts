import { describe, expect, it } from 'vitest';
import { csvCell, toCsv } from './csv';
import { decodeUtf8, normalizeHeader, parseImportCsv } from './csvImport';

describe('CSV writing', () => {
  it('quotes per RFC 4180 and guards against formulas', () => {
    expect(csvCell('plain')).toBe('plain');
    expect(csvCell('a,b')).toBe('"a,b"');
    expect(csvCell('say "hi"')).toBe('"say ""hi"""');
    expect(csvCell('two\nlines')).toBe('"two\nlines"');
    expect(csvCell('=HYPERLINK("x")')).toBe('"\'=HYPERLINK(""x"")"');
    expect(csvCell('-5')).toBe("'-5");
    expect(csvCell(-5)).toBe('-5');
    expect(csvCell(null)).toBe('');
    expect(csvCell(true)).toBe('true');
  });

  it('writes a header row and CRLF lines in column order', () => {
    const csv = toCsv(
      [{ a: 'x', b: 2, c: null }],
      [{ key: 'b' }, { key: 'a', header: 'Name' }, { key: 'c' }],
    );
    expect(csv).toBe('b,Name,c\r\n2,x,\r\n');
  });
});

describe('CSV import parsing', () => {
  const sample = [
    '\uFEFFAsset_Tag , Name,Category,brand,model,serial_number,Condition,location,department,description,status,id',
    'LAP-0001,Dell XPS 13,Laptop,Dell,9340,SN-48213,New,HQ,IT,"16 GB, 512 GB SSD",available,1',
    ',Office chair,Furniture,,,,good,HQ,,,,',
    '',
    ',,,,,,,,,,,',
    'PHN-0007,iPhone 15,Phone,Apple,A3090,F2LXK1,fair,Warehouse,Sales,"Screen has a ""minor"" scratch\nand a dent",,',
  ].join('\r\n');

  it('maps headers case-insensitively, drops unknown columns and blank values', () => {
    const result = parseImportCsv(sample);
    if (!result.ok) throw new Error(result.error);
    const { rows, ignored, columns, lines } = result.value;
    expect(ignored).toEqual(['status', 'id']);
    expect(columns).toContain('asset_tag');
    expect(rows).toHaveLength(3);
    expect(rows[0]).toEqual({
      asset_tag: 'LAP-0001',
      name: 'Dell XPS 13',
      category: 'Laptop',
      brand: 'Dell',
      model: '9340',
      serial_number: 'SN-48213',
      condition: 'New',
      location: 'HQ',
      department: 'IT',
      description: '16 GB, 512 GB SSD',
    });
    expect(rows[1]).toEqual({
      name: 'Office chair',
      category: 'Furniture',
      condition: 'good',
      location: 'HQ',
    });
    expect(rows[2]?.description).toBe('Screen has a "minor" scratch\nand a dent');
    expect(lines).toEqual([2, 3, 6]);
  });

  it('accepts spaced headers', () => {
    expect(normalizeHeader(' Serial Number ')).toBe('serial_number');
  });

  it.each([
    [';', 'Name;Category;Description\n"Drill; big";Tools;1,5 kg'],
    ['\t', 'Name\tCategory\tDescription\nDrill; big\tTools\t1,5 kg'],
  ])('reads files separated by %j', (_, source) => {
    const result = parseImportCsv(source);
    expect(result.ok && result.value.rows).toEqual([
      { name: 'Drill; big', category: 'Tools', description: '1,5 kg' },
    ]);
  });

  it('requires name and category columns', () => {
    const result = parseImportCsv('asset_tag,brand\nA,B');
    expect(result).toEqual({
      ok: false,
      error: 'The header row needs the columns “name” and “category”.',
    });
  });

  it('rejects duplicate columns, empty files and files without rows', () => {
    expect(parseImportCsv('name,Name,category\na,b,c').ok).toBe(false);
    expect(parseImportCsv('\n\n')).toEqual({ ok: false, error: 'The file is empty.' });
    expect(parseImportCsv('name,category\n\n')).toEqual({
      ok: false,
      error: 'The file has a header row but no data rows.',
    });
  });

  it('rejects more than 1000 rows', () => {
    const big = ['name,category', ...Array.from({ length: 1001 }, (_, i) => `A${i},Laptop`)].join(
      '\n',
    );
    const result = parseImportCsv(big);
    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.error).toMatch(/1001 rows/);
  });

  it('reports an unclosed quote', () => {
    const result = parseImportCsv('name,category\n"Laptop,Phone');
    expect(result.ok).toBe(false);
  });

  it('refuses non-UTF-8 bytes', () => {
    expect(decodeUtf8(new Uint8Array([0x63, 0x61, 0x66, 0xe9]).buffer)).toBeNull();
    expect(decodeUtf8(new TextEncoder().encode('café').buffer)).toBe('café');
  });
});
