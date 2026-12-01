import { Toaster as Sonner, type ToasterProps } from "sonner";

function Toaster(props: ToasterProps) {
  return (
    <Sonner
      position="bottom-center"
      toastOptions={{
        classNames: {
          toast: "!rounded-[16px] !bg-ink !text-white !border-0 !font-sans !font-semibold !text-[13px] !shadow-pop",
          actionButton: "!bg-transparent !text-accent-soft !font-extrabold",
          description: "!text-white/70",
        },
      }}
      {...props}
    />
  );
}

export { Toaster };
