import { ConsoleView } from './components/ConsoleView';
import { useConsole } from './useConsole';

export function App() {
  return <ConsoleView api={useConsole()} />;
}
