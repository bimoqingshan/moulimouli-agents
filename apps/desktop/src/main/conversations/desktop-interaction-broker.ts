interface Interaction {
	readonly requestId: string;
	readonly sessionId: string;
}

interface Presenter<Request> {
	present(request: Request): void;
	resolved(event: Interaction): void;
}

/** One pending decision per request, shared by the window and authorized phones. */
export class DesktopInteractionBroker<Request extends Interaction, Answer> {
	private presenter?: Presenter<Request>;
	private readonly pending = new Map<
		string,
		{
			request: Request;
			finish: (answer: Answer) => void;
			validate?: (answer: Answer) => boolean;
		}
	>();
	private readonly listeners = new Set<(opened: boolean) => void>();

	constructor(private readonly cancelled: Answer) {}

	setPresenter(presenter: Presenter<Request>): () => void {
		this.presenter = presenter;
		return () => {
			if (this.presenter !== presenter) return;
			this.cancelAll();
			this.presenter = undefined;
		};
	}

	isAvailable(): boolean {
		return this.presenter !== undefined;
	}

	protected waitFor(request: Request, signal?: AbortSignal, validate?: (answer: Answer) => boolean): Promise<Answer> {
		const presenter = this.presenter;
		const { requestId, sessionId } = request;
		if (!presenter || signal?.aborted || this.pending.has(requestId)) return Promise.resolve(this.cancelled);
		return new Promise<Answer>((resolve, reject) => {
			const onAbort = () => finish(this.cancelled);
			const finish = (answer: Answer) => {
				if (this.pending.get(requestId)?.request !== request) return;
				this.pending.delete(requestId);
				signal?.removeEventListener("abort", onAbort);
				resolve(answer);
				presenter.resolved({ requestId, sessionId });
				for (const listener of this.listeners) listener(false);
			};
			this.pending.set(requestId, { request, finish, validate });
			signal?.addEventListener("abort", onAbort, { once: true });
			try {
				presenter.present(request);
			} catch (error) {
				reject(error);
				finish(this.cancelled);
				return;
			}
			if (this.pending.has(requestId)) for (const listener of this.listeners) listener(true);
		});
	}

	listPending(): Request[] {
		return Array.from(this.pending.values(), (entry) => entry.request);
	}

	onChanged(listener: (opened: boolean) => void): () => void {
		this.listeners.add(listener);
		return () => this.listeners.delete(listener);
	}

	respond(requestId: string, answer: Answer): "missing" | "invalid" | "accepted" {
		const entry = this.pending.get(requestId);
		if (!entry) return "missing";
		if (entry.validate && !entry.validate(answer)) return "invalid";
		entry.finish(answer);
		return "accepted";
	}

	cancelAll(): void {
		for (const entry of this.pending.values()) entry.finish(this.cancelled);
	}
}
