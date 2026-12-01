import * as React from "react";
import { Slot } from "radix-ui";
import { cva, type VariantProps } from "class-variance-authority";
import { cn } from "@/lib/utils";

// shadcn/ui Button with the Fuel look: pill shapes, accent green, warm neutrals.
const buttonVariants = cva(
  "inline-flex items-center justify-center gap-2 whitespace-nowrap rounded-full text-sm font-bold transition-[background,color,box-shadow,opacity] disabled:pointer-events-none disabled:opacity-50 [&_svg]:pointer-events-none [&_svg:not([class*='size-'])]:size-4 shrink-0 [&_svg]:shrink-0 outline-none focus-visible:ring-2 focus-visible:ring-accent/50",
  {
    variants: {
      variant: {
        default: "bg-accent text-white shadow-soft hover:bg-accent-text",
        destructive: "bg-danger text-white shadow-soft hover:bg-danger/90",
        outline: "border-[1.5px] border-input bg-surface text-ink hover:bg-bg",
        secondary: "bg-surface text-ink shadow-soft hover:bg-line-2",
        ghost: "text-ink hover:bg-line-2",
        soft: "bg-accent-bg text-accent-text hover:bg-accent-soft/60",
        link: "text-accent-text underline-offset-4 hover:underline px-0",
        recipe: "bg-recipe-bg text-recipe hover:bg-recipe-line/60",
      },
      size: {
        default: "h-10 px-4",
        sm: "h-8 px-3 text-[13px]",
        lg: "h-12 px-6 text-[15px]",
        icon: "size-11 shadow-soft bg-surface hover:bg-line-2",
        iconSm: "size-8",
      },
    },
    defaultVariants: { variant: "default", size: "default" },
  },
);

function Button({
  className, variant, size, asChild = false, ...props
}: React.ComponentProps<"button"> & VariantProps<typeof buttonVariants> & { asChild?: boolean }) {
  const Comp = asChild ? Slot.Root : "button";
  return <Comp data-slot="button" className={cn(buttonVariants({ variant, size, className }))} {...props} />;
}

export { Button, buttonVariants };
