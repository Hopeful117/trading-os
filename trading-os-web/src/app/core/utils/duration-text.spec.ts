import { durationText } from './duration-text';

describe('durationText', () => {
  it.each([
    [0, '0 s'],
    [42, '42 s'],
    [120, '2 min'],
    [465, '7 min 45 s'],
    [3600, '1 h'],
    [3725, '1 h 2 min'],
  ])('writes %i seconds as "%s"', (seconds, text) => expect(durationText(seconds)).toBe(text));
});
