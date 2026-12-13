import { Ban, Coins, DatabaseBackup, Flag, LayoutGrid, Lock, LucideIcon, MapPin, MessageCircle, Package, ScrollText, Search, Send, Settings, ShieldCheck, Sparkles, Terminal, UserCog, Users } from 'lucide-react';

/** Monochrome line icon for each nav route, shown beside its code (NAV_CODES). */
export const NAV_ICONS: Record<string, LucideIcon> = {
  '/': LayoutGrid,
  '/players': Users,
  '/economy': Coins,
  '/warps': MapPin,
  '/kits': Package,
  '/holograms': Sparkles,
  '/discord': MessageCircle,
  '/permissions': ShieldCheck,
  '/backups': DatabaseBackup,
  '/commands': Terminal,
  '/logs': ScrollText,
  '/report': Send,
  '/reports': Flag,
  '/ip-bans': Ban,
  '/jails': Lock,
  '/users': UserCog,
  '/lookup': Search,
  '/settings': Settings,
};

/** Nav icon for a route; stroke follows the link colour. Decorative: the label is the name. */
export function NavIcon({ href }: { href: string }) {
  const Icon = NAV_ICONS[href];
  return Icon ? <Icon className="navrail-icon" size={16} strokeWidth={1.75} aria-hidden="true" /> : <span aria-hidden="true" />;
}
