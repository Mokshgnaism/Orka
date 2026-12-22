import { fromDefinition, toDefinition } from './definition';
import { autoLayout } from './layout';
import type { Doc, Json } from './types';

/** The definition to send, together with how it was drawn. */
export const toSource = (doc: Doc) => ({ ...toDefinition(doc), drawing: JSON.stringify(doc) });

/** Compares meaning: defaults left out by the server and generated names do not matter. */
const meaning = (json: Json): string => JSON.stringify(toDefinition(fromDefinition(json)));

/** Opens a published definition, arranged as it was drawn when the drawing still says the same as what runs. */
export function openSource(text: string): Doc {
  const { drawing, ...definition } = JSON.parse(text) as { [key: string]: Json };
  const plain = fromDefinition(definition);
  if (typeof drawing === 'string') {
    try {
      const drawn = JSON.parse(drawing) as Doc;
      if (meaning(toDefinition(drawn)) === JSON.stringify(toDefinition(plain))) return drawn;
    } catch { /* an unreadable drawing is drawn again */ }
  }
  return autoLayout(plain);
}
