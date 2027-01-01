import { describe, expect, it } from 'vitest';
import { faceColor, initials, possessive } from './people';

describe('people', () => {
  it('takes initials from any kind of name', () => {
    expect(initials('Jonas Weber')).toBe('JW');
    expect(initials('Haus Morgen Immobilien')).toBe('HM');
    expect(initials('bär')).toBe('BÄ');
    expect(initials('Ölfirma & Söhne')).toBe('ÖS');
    expect(initials('  ')).toBe('?');
  });

  it('gives a name the colour of the approved screens', () => {
    expect(faceColor('Klein Elektro')).toBe('#FFD9CB');
    expect(faceColor('Jonas Weber')).toBe('#C9F0E4');
    expect(faceColor('Mia Krüger')).toBe('#FFE9A8');
  });

  it('writes the possessive', () => {
    expect(possessive('Mia')).toBe('Mia’s');
    expect(possessive('Jonas')).toBe('Jonas’');
  });
});
