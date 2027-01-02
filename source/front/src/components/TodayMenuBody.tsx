import { parseTodayMenu, splitFlowStep } from "@/lib/todayMenu";

/** 今日のメニューの本文。見出しごとの枠に分け、練習の流れには射つ順の番号を付ける */
export default function TodayMenuBody({ body }: { body: string }) {
  return (
    <div className="TodayMenuText stack tight">
      {parseTodayMenu(body).map((section, sectionIndex) => (
        <section
          key={sectionIndex}
          className={`menu-section panel ${section.kind}`}
        >
          {section.heading && <h3>{section.heading}</h3>}
          {section.blocks.map((block, blockIndex) => {
            if (block.type === "text") {
              return (
                <p
                  key={blockIndex}
                  className="pre-wrap"
                >
                  {block.text}
                </p>
              );
            }
            if (section.kind === "flow") {
              return (
                <ol
                  key={blockIndex}
                  className="menu-flow"
                >
                  {block.items.map((item, itemIndex) => {
                    const { lead, detail } = splitFlowStep(item);
                    return (
                      <li key={itemIndex}>
                        <span className="menu-flow-lead">{lead}</span>
                        {detail && <span className="menu-flow-detail">{detail}</span>}
                      </li>
                    );
                  })}
                </ol>
              );
            }
            return (
              <ul key={blockIndex}>
                {block.items.map((item, itemIndex) => (
                  <li key={itemIndex}>{item}</li>
                ))}
              </ul>
            );
          })}
        </section>
      ))}
    </div>
  );
}
