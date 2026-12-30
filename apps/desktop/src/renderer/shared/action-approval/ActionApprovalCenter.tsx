import { useSetAtom } from "jotai";
import { useEffect } from "react";
import { autoRejectActionApprovalAtom, enqueueActionApprovalAtom } from "../store/action-approval-atoms";

export function ActionApprovalCenter(): null {
	const enqueue = useSetAtom(enqueueActionApprovalAtom);
	const autoReject = useSetAtom(autoRejectActionApprovalAtom);

	useEffect(() => {
		const disposeRequest = window.astravia.actionApproval.onRequest((request) => {
			enqueue(request);
		});
		const disposeResolved = window.astravia.actionApproval.onResolved((event) => {
			autoReject(event.approvalId);
		});
		return () => {
			disposeRequest();
			disposeResolved();
		};
	}, [autoReject, enqueue]);

	return null;
}
