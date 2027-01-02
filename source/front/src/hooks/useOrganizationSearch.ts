import { useEffect, useState } from "react";
import { searchOrganizations, type OrganizationSummary } from "@/lib/api";

/** 打ち終わりを待つ長さ。一文字ごとに API を叩かない */
const SEARCH_DELAY_MS = 300;

/** 打った文字で名前が始まる組織(Combobox の候補)。空なら探さない */
export function useOrganizationSearch(input: string): Array<OrganizationSummary> {
  const [options, setOptions] = useState<Array<OrganizationSummary>>([]);

  useEffect(() => {
    const text = input.trim();
    if (text === "") {
      setOptions([]);
      return;
    }
    let cancelled = false;
    const timer = setTimeout(async () => {
      try {
        const results = await searchOrganizations(text);
        if (!cancelled) setOptions(results);
      } catch {
        if (!cancelled) setOptions([]);
      }
    }, SEARCH_DELAY_MS);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [input]);

  return options;
}
