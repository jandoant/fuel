import * as React from "react";
import { Dialog as SheetPrimitive } from "radix-ui";
import { XIcon } from "lucide-react";
import { cn } from "@/lib/utils";

// shadcn/ui Sheet. "bottom" is the phone's bottom sheet (20 px top radius, grab handle); on wide screens it becomes
// a centred panel so it doesn't stretch across a desktop monitor.
function Sheet(props: React.ComponentProps<typeof SheetPrimitive.Root>) {
  return <SheetPrimitive.Root data-slot="sheet" {...props} />;
}
const SheetTrigger = SheetPrimitive.Trigger;
const SheetClose = SheetPrimitive.Close;

function SheetContent({
  className, children, side = "bottom", hideClose, ...props
}: React.ComponentProps<typeof SheetPrimitive.Content> & { side?: "left" | "right" | "bottom"; hideClose?: boolean }) {
  return (
    <SheetPrimitive.Portal>
      <SheetPrimitive.Overlay className="fixed inset-0 z-50 bg-[rgba(23,25,27,0.42)]" />
      <SheetPrimitive.Content
        data-slot="sheet-content"
        className={cn(
          "fixed z-50 flex flex-col bg-surface shadow-pop outline-none",
          side === "left" && "inset-y-0 left-0 h-full w-[300px] max-w-[85vw] bg-bg",
          side === "right" && "inset-y-0 right-0 h-full w-[420px] max-w-[92vw]",
          side === "bottom" &&
            "inset-x-0 bottom-0 max-h-[92dvh] rounded-t-[20px] md:inset-x-auto md:left-1/2 md:bottom-auto md:top-1/2 md:w-[520px] md:max-h-[86dvh] md:-translate-x-1/2 md:-translate-y-1/2 md:rounded-[22px]",
          className,
        )}
        {...props}
      >
        {side === "bottom" && <div aria-hidden className="mx-auto mt-2 h-1 w-10 shrink-0 rounded-full bg-track md:hidden" />}
        {children}
        {!hideClose && (
          <SheetPrimitive.Close className="absolute right-3 top-3 grid size-9 place-items-center rounded-full text-muted hover:bg-line-2" aria-label="Close">
            <XIcon className="size-4" />
          </SheetPrimitive.Close>
        )}
      </SheetPrimitive.Content>
    </SheetPrimitive.Portal>
  );
}

function SheetTitle({ className, ...props }: React.ComponentProps<typeof SheetPrimitive.Title>) {
  return <SheetPrimitive.Title className={cn("text-[17px] font-extrabold", className)} {...props} />;
}
function SheetDescription({ className, ...props }: React.ComponentProps<typeof SheetPrimitive.Description>) {
  return <SheetPrimitive.Description className={cn("text-[13px] font-semibold text-muted", className)} {...props} />;
}

export { Sheet, SheetTrigger, SheetClose, SheetContent, SheetTitle, SheetDescription };
