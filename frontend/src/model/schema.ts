import type { Json } from './types';

/** A form field, the friendly view of one property in a JSON schema. */
export interface Field { name: string; title: string; type: 'text' | 'number' | 'integer' | 'yesno' | 'choice'; required: boolean; choices: string[] }

type Obj = { [key: string]: Json };
const isObj = (v: unknown): v is Obj => typeof v === 'object' && v !== null && !Array.isArray(v);
const TYPES = { text: 'string', number: 'number', integer: 'integer', yesno: 'boolean', choice: 'string' } as const;

export function parseSchema(text: string): Obj | null {
  try {
    const value = JSON.parse(text);
    return isObj(value) ? value : null;
  } catch { return null; }
}

/** The fields of a schema, or null when it says more than the form editor can show. */
export function toFields(text: string): Field[] | null {
  const schema = parseSchema(text);
  if (!schema || schema.type !== 'object') return null;
  if (Object.keys(schema).some((k) => !['type', 'properties', 'required'].includes(k))) return null;
  const properties = schema.properties ?? {};
  const required = schema.required ?? [];
  if (!isObj(properties) || !Array.isArray(required) || required.some((r) => typeof r !== 'string' || !(r in properties))) return null;
  const fields: Field[] = [];
  for (const [name, p] of Object.entries(properties)) {
    if (!isObj(p) || Object.keys(p).some((k) => !['type', 'title', 'enum'].includes(k))) return null;
    if (p.title !== undefined && typeof p.title !== 'string') return null;
    const choices = p.enum;
    let type: Field['type'];
    if (choices !== undefined) {
      if (p.type !== 'string' || !Array.isArray(choices) || choices.some((c) => typeof c !== 'string')) return null;
      type = 'choice';
    } else if (p.type === 'string') type = 'text';
    else if (p.type === 'number' || p.type === 'integer') type = p.type;
    else if (p.type === 'boolean') type = 'yesno';
    else return null;
    fields.push({ name, title: (p.title as string) ?? '', type, required: required.includes(name), choices: (choices as string[]) ?? [] });
  }
  return fields;
}

export function fromFields(fields: Field[]): string {
  const schema: Obj = { type: 'object' };
  if (fields.length > 0) {
    schema.properties = Object.fromEntries(fields.map((f) => [f.name, {
      type: TYPES[f.type], ...(f.title ? { title: f.title } : {}), ...(f.type === 'choice' ? { enum: f.choices } : {}),
    }]));
    const required = fields.filter((f) => f.required).map((f) => f.name);
    if (required.length > 0) schema.required = required;
  }
  return JSON.stringify(schema);
}

/** Every property the schema names, for suggestions. Works for schemas the form editor cannot show. */
export function propertiesOf(text: string): { name: string; type?: string; choices?: Json[] }[] {
  const properties = parseSchema(text)?.properties;
  if (!isObj(properties)) return [];
  return Object.entries(properties).map(([name, p]) => ({
    name, type: isObj(p) && typeof p.type === 'string' ? p.type : undefined, choices: isObj(p) && Array.isArray(p.enum) ? p.enum : undefined,
  }));
}
