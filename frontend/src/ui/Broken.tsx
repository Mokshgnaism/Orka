import { Component, type ReactNode } from 'react';

/** Instead of a blank page when something in a page goes wrong. The menu stays, and another page can be opened. */
export class Broken extends Component<{ children: ReactNode }, { error: Error | null }> {
  state = { error: null as Error | null };
  static getDerivedStateFromError(error: Error) { return { error }; }
  render() {
    const { error } = this.state;
    if (!error) return this.props.children;
    return (
      <main className="grid flex-1 place-items-center p-6">
        <div role="alert" className="max-w-lg">
          <h1 className="mb-2 text-lg font-semibold">This page could not be shown</h1>
          <p className="mb-4 text-muted">Loading it again usually helps. What you drew in the builder is saved.</p>
          <button type="button" className="btn btn-ink" onClick={() => location.reload()}>Load again</button>
          <details className="mt-5 text-muted"><summary>What went wrong</summary><pre className="mt-2 overflow-auto rounded-md bg-sunken p-3 text-xs whitespace-pre-wrap">{error.message}</pre></details>
        </div>
      </main>
    );
  }
}
