/**
 * Full-body Minecraft character render (vzge.me), shown on a square graticule plate
 * (.render-frame): no colour blob, no drop shadow, no rounding.
 */
export default function PlayerRender({
  uuid,
  size = 160,
  className = '',
}: {
  uuid: string | null | undefined;
  /** Height of the character render itself, in px. */
  size?: number;
  className?: string;
}) {
  if (!uuid) return null;

  // vzge.me renders at whatever pixel height you ask for: request 2x for a
  // crisp image on high-DPI screens without inflating the DOM element itself.
  const src = `https://vzge.me/full/${Math.round(size * 2)}/${uuid}.png`;

  return (
    <div className={`render-frame ${className}`}>
      <img src={src} alt="" style={{ height: size }} />
    </div>
  );
}
