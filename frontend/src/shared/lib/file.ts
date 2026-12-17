/** A file's content in base64, read without holding up the page. */
export function readBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onerror = () => reject(reader.error ?? new Error('The file could not be read'))
    reader.onload = () => {
      // "data:<type>;base64,<content>"
      const content = typeof reader.result === 'string' ? reader.result.split(',')[1] : undefined
      if (content) resolve(content)
      else reject(new Error('The file is empty'))
    }
    reader.readAsDataURL(file)
  })
}
