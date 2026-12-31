import type { Texts } from "..";
import { common } from "./common";
import { diary } from "./diary";
import { finances } from "./finances";
import { game } from "./game";
import { goal } from "./goal";
import { guide } from "./guide";
import { home } from "./home";
import { legal } from "./legal";
import { match } from "./match";
import { profile } from "./profile";
import { settings } from "./settings";
import { sightMarks } from "./sightMarks";
import { stats } from "./stats";
import { support } from "./support";
import { todayMenu } from "./todayMenu";

export const texts: Texts = {
  ...common,
  home,
  stats,
  finances,
  game,
  goal,
  guide,
  match,
  profile,
  settings,
  sightMarks,
  support,
  todayMenu,
  diary,
  legal,
};
