import { type ClassValue, clsx } from "clsx";
import { extendTailwindMerge } from "tailwind-merge";

// tailwind-merge has to know the DESIGN.md type tokens, or it treats text-body (size) and text-ink (color)
// as the same group and drops one of them.
const twMerge = extendTailwindMerge({
  extend: {
    classGroups: {
      "font-size": [
        { text: ["heading-lg", "heading-md", "heading-sm", "body", "body-medium", "body-sm", "body-sm-medium", "button", "code"] },
      ],
    },
  },
});

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}
