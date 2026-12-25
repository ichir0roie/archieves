import type { Texts } from "..";
import { common } from "./common";
import { diary } from "./diary";
import { game } from "./game";
import { guide } from "./guide";
import { home } from "./home";
import { legal } from "./legal";
import { match } from "./match";
import { profile } from "./profile";
import { settings } from "./settings";
import { sightMarks } from "./sightMarks";
import { stats } from "./stats";
import { support } from "./support";

export const texts: Texts = {
  ...common,
  home,
  stats,
  game,
  guide,
  match,
  profile,
  settings,
  sightMarks,
  support,
  diary,
  legal,
};
