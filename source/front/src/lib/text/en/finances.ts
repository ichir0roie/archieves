import type { finances as ja } from "../ja/finances";

/** Income and costs of running the service, and tips (app/finances/page.tsx) */
export const finances: typeof ja = {
  title: "Income and costs",
  link: "See our income and costs",
  description: "What came in and what it cost to run this service, in US dollars. Each month is published after it ends.",
  empty: "No month has been published yet",
  items: {
    subscription_usd: "Subscriptions",
    tip_usd: "Tips",
    ai_usd: "AI (Anthropic)",
    aws_usd: "Servers (AWS)",
    fee_usd: "Payment fees",
    maintenance_usd: "Maintenance",
  },
  left: "Left over",
  short: "Shortfall",
  tip: {
    title: "Tips",
    description: "Only if you feel like it. Tips go to servers, AI and maintenance. The features you can use are the same either way.",
    confirm: (amount: string) => `A tip of ${amount} will be added to this month's bill.`,
    add: "Add the tip",
    thisMonth: (amount: string) => `Your tips this month: ${amount}. Thank you.`,
  },
  form: {
    title: "Enter the costs of a month",
    description: "Entering the costs of a month that has ended publishes it to everyone. Choose a published month to correct it. Subscriptions, tips and AI are counted from our records.",
    month: "Month",
    usd: (item: string) => `${item} (USD)`,
    save: "Save and publish",
  },
};
