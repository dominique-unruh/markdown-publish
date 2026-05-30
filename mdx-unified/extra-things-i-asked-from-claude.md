  - Replace IntelliJ jump-to-source with emacsclient (after the IntelliJ HTTP path produced no result).                                                
  - Fix Alt+click producing no effect — diagnosed as Linux WM intercepting Alt; switched the trigger to Ctrl+Shift+click.
  - Improve source resolution within long paragraphs — paragraph-level was too coarse; clicks in the middle of a paragraph jumped to its start.        
  - First attempt: empty marker tags at every text-start position (didn't work — clicks after a formula still jumped to paragraph start because the    
  nearest marker wasn't found correctly).                                                                                                              
  - Re-encoding fix: drop empty marker tags and instead put data-start / data-end attributes on every emitted HTML element, then resolve clicks by:    
    - anchor = previous sibling's data-end, else parent's data-start                                                                                   
    - advance character-by-character (counting newlines) from anchor to click offset                                                                   
  - Lean authoring syntax:                                                                                                                             
    - $...$ / $$...$$ math via remark-math                                                                                                             
    - # / ## / ### markdown headings instead of <Section>
    - leaner syntax for custom components (directives instead of JSX)                                                                                  
  - Confirm/explain arbitrary syntax extensions are possible and describe the layers.                                                                  
  - Implement "Layer 1": :::if[expr] / :::unless[expr] directives, with the bracket text parsed by acorn into a real JS expression                     
  (mdxJsxAttributeValueExpression with estree data) — not a string eval. Bodies remain normal markdown.                                                
  - Update README.md to describe the final architecture, including Ctrl+Shift+click and the lean syntax.
 
