import Link from "next/link";

export default function NotFound() {
  return (
    <div className="glass mx-auto mt-16 max-w-md p-8 text-center">
      <p className="font-mono text-sm text-emerald-300">404</p>
      <p className="mt-2 text-lg font-semibold text-white">This page left the stage</p>
      <Link href="/" className="btn-primary mt-6">
        Browse events
      </Link>
    </div>
  );
}
