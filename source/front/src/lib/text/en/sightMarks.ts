import type { sightMarks as ja } from "../ja/sightMarks";

export const sightMarks: typeof ja = {
  title: "Sight marks",
  description:
    "Keep your sight setting, or your crawl for barebow, for each bow type and distance. The game setup shows the mark for the distance you choose.",
  empty: "Nothing written yet",
  add: "Add a distance",
  addTitle: "Write a sight mark",
  editTitle: "Edit the sight mark",
  latest: "Last sight mark",
  write: "Write a sight mark",
  rewrite: "Rewrite",
  update: "New mark",
  target: (bowType: string, distanceM: number) => `${bowType} ${distanceM}m`,
  date: (date: string) => {
    const [year, month, day] = date.split("-");
    return `${year}/${Number(month)}/${Number(day)}`;
  },
  edit: (date: string, value: string) => `Edit ${value} from ${date}`,
  value: "Sight mark",
  valueHint: "A number or words, such as 4.2 or 3 stitches down",
  note: "Note (optional)",
  recordedOn: "Date",
  recordedOnHint: "Writing again on the same day overwrites it. Another day keeps the earlier marks.",
  deleteTitle: "Delete the sight mark",
  deleteConfirm: (date: string, value: string) => `Delete "${value}" from ${date}? This cannot be undone.`,
};
