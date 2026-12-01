import * as React from "react";
import { cva, type VariantProps } from "class-variance-authority";
import { cn } from "@/lib/utils";

const badgeVariants = cva("inline-flex shrink-0 items-center gap-1 whitespace-nowrap rounded-full px-2 py-0.5 text-[10px] font-extrabold", {
  variants: {
    variant: {
      ok: "bg-accent-bg text-accent-text",
      warning: "bg-warn-bg text-warn",
      danger: "bg-danger-bg text-danger",
      none: "bg-line-2 text-muted",
      recipe: "bg-recipe-bg text-recipe",
      outline: "border border-recipe-line text-recipe font-bold",
      neutral: "bg-bg text-muted font-bold",
    },
  },
  defaultVariants: { variant: "none" },
});

function Badge({ className, variant, ...props }: React.ComponentProps<"span"> & VariantProps<typeof badgeVariants>) {
  return <span data-slot="badge" className={cn(badgeVariants({ variant }), className)} {...props} />;
}

export { Badge, badgeVariants };
