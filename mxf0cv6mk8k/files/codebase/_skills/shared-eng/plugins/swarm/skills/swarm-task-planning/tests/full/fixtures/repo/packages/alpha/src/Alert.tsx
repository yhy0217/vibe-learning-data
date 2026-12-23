import { Alert as OldAlert } from "@old/ui/Alert";

export const Alert = (props: { text: string }) => (
  <OldAlert>{props.text}</OldAlert>
);
