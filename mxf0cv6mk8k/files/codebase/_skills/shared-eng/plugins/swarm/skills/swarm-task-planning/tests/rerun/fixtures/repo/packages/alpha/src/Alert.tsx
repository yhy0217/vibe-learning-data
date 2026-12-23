import { Alert as NewAlert } from "@new/ui/Alert";

export const Alert = (props: { text: string }) => (
  <NewAlert>{props.text}</NewAlert>
);
