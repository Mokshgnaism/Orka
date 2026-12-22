/** Schedules are stored as five crontab fields. The common ones have a form of their own. */
export type Repeat = 'none' | 'hourly' | 'daily' | 'weekdays' | 'weekly' | 'monthly' | 'custom';
export interface Schedule { repeat: Repeat; time: string; weekday: number; day: number; cron: string }
const DAYS = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];

export function readSchedule(cron: string): Schedule {
  const base: Schedule = { repeat: 'none', time: '09:00', weekday: 1, day: 1, cron };
  if (!cron.trim()) return base;
  const [minute, hour, day, month, weekday, ...rest] = cron.trim().split(/\s+/);
  const plain = (text: string | undefined, max: number) => text !== undefined && /^\d{1,2}$/.test(text) && Number(text) <= max;
  if (rest.length === 0 && month === '*' && plain(minute, 59)) {
    const time = `${(hour ?? '').padStart(2, '0')}:${minute.padStart(2, '0')}`;
    if (hour === '*' && day === '*' && weekday === '*') return { ...base, repeat: 'hourly', time: `00:${minute.padStart(2, '0')}` };
    if (plain(hour, 23)) {
      if (day === '*' && weekday === '*') return { ...base, repeat: 'daily', time };
      if (day === '*' && weekday === '1-5') return { ...base, repeat: 'weekdays', time };
      if (day === '*' && plain(weekday, 6)) return { ...base, repeat: 'weekly', time, weekday: Number(weekday) };
      if (plain(day, 31) && weekday === '*') return { ...base, repeat: 'monthly', time, day: Number(day) };
    }
  }
  return { ...base, repeat: 'custom' };
}

export function writeSchedule(s: Schedule): string {
  const [hour, minute] = s.time.split(':').map(Number);
  switch (s.repeat) {
    case 'none': return '';
    case 'hourly': return `${minute} * * * *`;
    case 'daily': return `${minute} ${hour} * * *`;
    case 'weekdays': return `${minute} ${hour} * * 1-5`;
    case 'weekly': return `${minute} ${hour} * * ${s.weekday}`;
    case 'monthly': return `${minute} ${hour} ${s.day} * *`;
    case 'custom': return s.cron.trim();
  }
}

export function describe(cron: string): string {
  const s = readSchedule(cron);
  switch (s.repeat) {
    case 'none': return 'No schedule';
    case 'hourly': return s.time === '00:00' ? 'Every hour' : `Every hour at :${s.time.slice(3)}`;
    case 'daily': return `Every day at ${s.time}`;
    case 'weekdays': return `Weekdays at ${s.time}`;
    case 'weekly': return `Every ${DAYS[s.weekday]} at ${s.time}`;
    case 'monthly': return `Monthly on day ${s.day} at ${s.time}`;
    case 'custom': return s.cron;
  }
}
export const WEEKDAYS = DAYS;
