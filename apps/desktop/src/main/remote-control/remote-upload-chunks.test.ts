import { afterEach, describe, expect, it, vi } from "vitest";
import { RemoteUploadChunks } from "./remote-upload-chunks.js";

describe("remote upload chunks", () => {
	afterEach(() => {
		vi.useRealTimers();
	});
	const first = { offset: 0, total: 5, data: "YWJj" };
	function fixture() {
		const receiver = new RemoteUploadChunks();
		const accept = (chunk: unknown) => receiver.accept({ chunk }, "phone", ["knowledge", "books", "name.pdf"]);
		const result = accept(first);
		if (!("transferId" in result)) throw new Error("missing continuation");
		expect(result.nextOffset).toBe(3);
		return {
			receiver,
			accept,
			transferId: result.transferId,
			end: { transferId: result.transferId, total: 5, offset: 3, data: "ZGU=" },
		};
	}
	it("validates ordering, length, encoding and the final bytes", () => {
		const { accept, end } = fixture();
		for (const change of [{ offset: -1 }, { offset: 4 }, { total: 6 }, { data: "ZGU=!" }, { data: "ZGVm" }]) {
			expect(() => accept({ ...end, ...change })).toThrow();
		}
		expect(accept(end)).toEqual(Buffer.from("abcde"));
		expect(() => accept(end)).toThrow();
		expect(() => accept({ ...first, total: 10 * 1024 * 1024 + 1 })).toThrow();
	});
	it("limits concurrent buffers and releases a slot when the owning device leaves", () => {
		const { receiver, accept, end } = fixture();
		for (let index = 0; index < 3; index++) receiver.accept({ chunk: first }, "other", [String(index)]);
		expect(() => accept(first)).toThrow(expect.objectContaining({ code: "busy" }));
		receiver.clear("other");
		expect(accept(first)).toHaveProperty("nextOffset", 3);
		expect(accept(end)).toEqual(Buffer.from("abcde"));
		receiver.clear();
	});

	it("releases incomplete uploads on cancel, timeout, disconnect or mirror shutdown", () => {
		vi.useFakeTimers();
		for (const stop of ["cancel", "timeout", "offline", "stop"]) {
			const { receiver, accept, transferId, end } = fixture();
			if (stop === "cancel") expect(accept({ transferId, cancel: true })).toEqual({ cancelled: true });
			if (stop === "timeout") vi.advanceTimersByTime(60_001);
			if (stop === "offline") receiver.clear("phone");
			if (stop === "stop") receiver.clear();
			expect(() => accept(end)).toThrow();
			expect(vi.getTimerCount()).toBe(0);
		}
	});
});
