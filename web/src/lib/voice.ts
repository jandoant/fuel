import * as React from "react";

/*
 * German voice entry in the browser (decision #39 on the phone): the Web Speech API with lang "de-DE". Chrome and
 * Edge send the audio to their speech service; Safari recognises on the device. Firefox has no recogniser, so the
 * app offers typing the same sentence instead.
 */

interface Recognition extends EventTarget {
  lang: string; interimResults: boolean; continuous: boolean; maxAlternatives: number;
  start(): void; stop(): void; abort(): void;
  onresult: ((e: { results: ArrayLike<ArrayLike<{ transcript: string }> & { isFinal: boolean }> }) => void) | null;
  onerror: ((e: { error: string }) => void) | null;
  onend: (() => void) | null;
}

function ctor(): (new () => Recognition) | null {
  const w = window as unknown as { SpeechRecognition?: new () => Recognition; webkitSpeechRecognition?: new () => Recognition };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
}

export const voiceSupported = () => ctor() != null;

export function useVoice(onFinal: (text: string) => void) {
  const [listening, setListening] = React.useState(false);
  const [interim, setInterim] = React.useState("");
  const [error, setError] = React.useState<string | null>(null);
  const rec = React.useRef<Recognition | null>(null);
  const finalRef = React.useRef(onFinal);
  finalRef.current = onFinal;

  const start = React.useCallback(() => {
    const C = ctor();
    if (!C) { setError("This browser can't listen. Type the sentence instead."); return; }
    rec.current?.abort();
    const r = new C();
    r.lang = "de-DE";
    r.interimResults = true;
    r.continuous = false;
    r.maxAlternatives = 1;
    let final = "";
    r.onresult = (e) => {
      let text = "";
      for (let i = 0; i < e.results.length; i++) {
        const res = e.results[i];
        if (res.isFinal) final += res[0].transcript; else text += res[0].transcript;
      }
      setInterim(final + text);
    };
    r.onerror = (e) => {
      setError(e.error === "not-allowed" ? "Microphone access was blocked. Allow it in the browser's site settings." : e.error === "no-speech" ? "Didn't hear anything. Try again." : `Speech recognition failed (${e.error}).`);
    };
    r.onend = () => {
      setListening(false);
      if (final.trim()) finalRef.current(final.trim());
    };
    setError(null);
    setInterim("");
    setListening(true);
    rec.current = r;
    r.start();
  }, []);

  const stop = React.useCallback(() => rec.current?.stop(), []);
  React.useEffect(() => () => rec.current?.abort(), []);
  return { listening, interim, error, start, stop, supported: voiceSupported() };
}
