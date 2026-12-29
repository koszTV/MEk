// Prawdziwy edytor (Lexical), jak w Messengerze. Tylko do testów. Zwykłe pole nie pokazuje błędów, które widać dopiero w nim.
import { createEditor, KEY_ENTER_COMMAND, TextNode, $getRoot, $createParagraphNode } from "lexical";
import { registerPlainText } from "@lexical/plain-text";
window.makeEditor = (box, send) => {
  const editor = createEditor({ namespace: "proba", onError: e => { throw e; } });
  editor.setRootElement(box); registerPlainText(editor);
  const clear = () => { const r = $getRoot(); r.clear(); r.append($createParagraphNode()); };
  const go = () => { const t = editor.getEditorState().read(() => $getRoot().getTextContent()); if (!t.trim()) return; send(t); editor.update(clear); };
  editor.update(clear);
  editor.registerNodeTransform(TextNode, n => { if (n.getTextContent().includes(":)")) n.setTextContent(n.getTextContent().replace(":)", "🙂")); });
  editor.registerCommand(KEY_ENTER_COMMAND, e => { e?.preventDefault(); go(); return true; }, 4);
  box.go = go;
};
