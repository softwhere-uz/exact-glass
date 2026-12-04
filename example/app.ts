// The exact-glass example's data module: the busy page the glass sits over. Bands of colour, a
// fine stripe and big words, so a blur shows as a blur (soft colour, unreadable words) and a
// tint alone would not (the stripe and the words would stay sharp).
import type { Answer, Result, Sources } from './app.contract.d.ts';

export const grants = '';

const bands: Result<'bands'> = [
  { id: 'stripe', title: 'Stripes', caption: 'Fine black and white, sharp under a tint, grey under a blur', paint: 'repeating-linear-gradient(45deg, #111111 0%, #111111 1.5%, #FFFFFF 1.5%, #FFFFFF 3%)', ink: '#E0115F' },
  { id: 'sunset', title: 'Sunset', caption: 'Coral into gold', paint: 'linear-gradient(135deg, #FF5F6D 0%, #FFC371 100%)', ink: '#FFFFFF' },
  { id: 'ocean', title: 'Ocean', caption: 'Teal into indigo', paint: 'linear-gradient(160deg, #00C9A7 0%, #0061FF 60%, #3A1C71 100%)', ink: '#FFFFFF' },
  { id: 'citrus', title: 'Citrus', caption: 'Lime, lemon, orange', paint: 'linear-gradient(90deg, #A8E063 0%, #F9F871 50%, #FF9A3C 100%)', ink: '#1B1B1B' },
  { id: 'grid', title: 'Checks', caption: 'Red and blue bars', paint: 'repeating-linear-gradient(90deg, #E63946 0%, #E63946 5%, #1D3557 5%, #1D3557 10%)', ink: '#FFFFFF' },
  { id: 'aurora', title: 'Aurora', caption: 'Magenta, violet, green', paint: 'linear-gradient(200deg, #F72585 0%, #7209B7 45%, #4CC9F0 75%, #80FFDB 100%)', ink: '#FFFFFF' },
  { id: 'dusk', title: 'Dusk', caption: 'Radial glow', paint: 'radial-gradient(circle, #FFD166 0%, #EF476F 45%, #26547C 100%)', ink: '#FFFFFF' },
  { id: 'mint', title: 'Mint', caption: 'Soft green and cream', paint: 'linear-gradient(120deg, #D4FC79 0%, #96E6A1 100%)', ink: '#14301C' },
  { id: 'zebra', title: 'Zebra', caption: 'Horizontal stripes', paint: 'repeating-linear-gradient(0deg, #000000 0%, #000000 4%, #FFEE00 4%, #FFEE00 8%)', ink: '#FFFFFF' },
  { id: 'berry', title: 'Berry', caption: 'Plum into peach', paint: 'linear-gradient(45deg, #5F0A87 0%, #A4508B 50%, #FFB199 100%)', ink: '#FFFFFF' },
];

const sources: Sources = {
  bands: (): Result<'bands'> => bands,
};
export const answer: Answer = (source, args, store, storage, native) =>
  sources[source](args, store, storage, native);
