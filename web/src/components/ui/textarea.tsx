import * as React from "react";
import { cn } from "@/lib/utils";

function Textarea({ className, ...props }: React.ComponentProps<"textarea">) {
  return (
    <textarea
      data-slot="textarea"
      className={cn(
        "min-h-20 w-full rounded-[12px] border-[1.5px] border-input bg-surface px-3 py-2 text-[14px] font-semibold text-ink outline-none placeholder:font-medium placeholder:text-subtle focus-visible:border-accent focus-visible:ring-2 focus-visible:ring-accent/20",
        className,
      )}
      {...props}
    />
  );
}

export { Textarea };
